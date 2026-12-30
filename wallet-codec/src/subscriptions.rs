//! Says what the program in a subscription's trigger does.
//!
//! The same checks as `inspect_subscription_trigger_action` in the desktop
//! wallet's addon (`iroha_js_host`). Anything but an exact billing, usage or
//! owner program is refused.

use iroha_data_model::{
    HasMetadata as _,
    events::{
        EventFilterBox,
        time::{ExecutionTime, TimeEventFilter},
    },
    subscription::{
        SUBSCRIPTION_METADATA_KEY, SUBSCRIPTION_TRIGGER_REF_METADATA_KEY, SubscriptionState,
        SubscriptionStatus, SubscriptionTriggerRef,
    },
    transaction::Executable,
    trigger::action::{Action, Repeats},
};
use iroha_primitives::json::Json;
use iroha_torii_shared::subscriptions::{owner, subscription_billing_binding_key, usage};
use ivm_abi::{encoding::wide, metadata::ProgramMetadata, syscalls::SYSCALL_SUBSCRIPTION_BILL};
use norito::json::{self, Value};

use crate::{Answer, object, text_of};

const OWNER_ACTIONS: [(&str, &str); 5] = [
    ("pause", "pause"),
    ("resume", "resume"),
    ("cancel", "cancel"),
    ("keep", "keep"),
    ("charge-now", "charge_now"),
];

pub(crate) fn inspect(encoded_action: Value) -> Answer {
    let action: Action = json::from_value(encoded_action).map_err(text_of)?;
    let Executable::Ivm(bytecode) = action.executable() else {
        return Err("the trigger does not run a program".into());
    };
    let trigger = if bytecode.as_ref() == billing_program() {
        repeating(&action, Repeats::Exactly(1))?;
        billing(&action)?
    } else if let Some(subscription) = usage::inspect(bytecode.as_ref()) {
        repeating(&action, Repeats::Indefinitely)?;
        metered(&action, &subscription.to_string())?
    } else {
        owned(&action)?
    };
    Ok(object([("trigger", trigger)]))
}

/// One system call that bills, then a halt.
fn billing_program() -> Vec<u8> {
    let mut program = ProgramMetadata::default().encode();
    program.extend_from_slice(&wide::encode_scall(SYSCALL_SUBSCRIPTION_BILL).to_le_bytes());
    program.extend_from_slice(&wide::encode_halt().to_le_bytes());
    program
}

fn repeating(action: &Action, expected: Repeats) -> Result<(), String> {
    if action.retry_policy().is_some() || action.repeats() != expected {
        return Err("the trigger repeats or retries in an unexpected way".into());
    }
    Ok(())
}

fn authority(account: &iroha_data_model::account::AccountId) -> Answer {
    iroha_js_codec::account_id_to_canonical_i105(account).map(Value::from).map_err(text_of)
}

fn billing(action: &Action) -> Answer {
    let charge_at_ms = match action.filter() {
        EventFilterBox::Time(TimeEventFilter(ExecutionTime::PreCommit)) => Value::Null,
        EventFilterBox::Time(TimeEventFilter(ExecutionTime::Schedule(schedule)))
            if schedule.period_ms.is_none() =>
        {
            Value::from(schedule.start_ms)
        }
        _ => return Err("the billing trigger does not run once".into()),
    };
    let reference: SubscriptionTriggerRef = action
        .metadata()
        .get(SUBSCRIPTION_TRIGGER_REF_METADATA_KEY)
        .ok_or("the billing trigger names no subscription")?
        .try_into_any_norito()
        .map_err(text_of)?;
    let binding = subscription_billing_binding_key(&reference.subscription_nft_id);
    if action.metadata().iter().len() != 2
        || action.metadata().get(&binding) != Some(&Json::new(true))
    {
        return Err("the billing trigger carries unexpected metadata".into());
    }
    Ok(object([
        ("version", Value::from(1_u64)),
        ("kind", Value::from("billing".to_owned())),
        ("authority", authority(action.authority())?),
        ("charge_at_ms", charge_at_ms),
        ("subscription_id", Value::from(reference.subscription_nft_id.to_string())),
    ]))
}

fn metered(action: &Action, subscription_id: &str) -> Answer {
    let EventFilterBox::ExecuteTrigger(filter) = action.filter() else {
        return Err("the usage trigger does not wait for a call".into());
    };
    let trigger_id = filter.trigger_id().ok_or("the usage trigger names no trigger")?;
    if filter.authority() != Some(action.authority()) || !action.metadata().is_empty() {
        return Err("the usage trigger may be called by someone else".into());
    }
    Ok(object([
        ("version", Value::from(1_u64)),
        ("kind", Value::from("usage".to_owned())),
        ("authority", authority(action.authority())?),
        ("subscription_id", Value::from(subscription_id.to_owned())),
        ("trigger_id", Value::from(trigger_id.to_string())),
    ]))
}

fn owned(action: &Action) -> Answer {
    let (id, expected, resulting) =
        owner::inspect(action).ok_or("the trigger runs an unexpected program")?;
    let before: SubscriptionState = expected
        .content
        .get(SUBSCRIPTION_METADATA_KEY)
        .ok_or("the trigger holds no subscription")?
        .try_into_any_norito()
        .map_err(text_of)?;
    let paused = before.status == SubscriptionStatus::Paused;
    let actions: Vec<Value> = OWNER_ACTIONS
        .into_iter()
        .filter(|(name, _)| owner::permits(&expected, paused, name, &resulting))
        .map(|(_, shown)| Value::from(shown.to_owned()))
        .collect();
    if actions.is_empty() || id == resulting.billing_trigger_id {
        return Err("the trigger changes the subscription in an unexpected way".into());
    }
    Ok(object([
        ("version", Value::from(1_u64)),
        ("kind", Value::from("owner".to_owned())),
        ("authority", authority(&expected.owned_by)?),
        ("trigger_id", Value::from(id.to_string())),
        ("subscription_id", Value::from(expected.id.to_string())),
        ("paused", Value::from(paused)),
        ("actions", Value::Array(actions)),
        ("resulting_subscription", json::to_value(&resulting).map_err(text_of)?),
    ]))
}
