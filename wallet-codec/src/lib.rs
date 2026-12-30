//! Turns wallet instructions into the bytes a transaction signs, and back.
//!
//! The desktop wallet does this with `iroha_js_codec` in its native addon. The
//! Swift and Android wallets use the same crate through one call: JSON in, JSON
//! out. No key, phrase or signature ever passes through here.

mod subscriptions;

use std::{
    panic::{AssertUnwindSafe, catch_unwind},
    slice,
};

use iroha_data_model::{
    account::address::ChainDiscriminantGuard,
    asset::AssetDefinitionId,
    isi::{InstructionBox, framed_instruction_payload},
    nexus::{PublicLanePreparationRequestV1, PublicLanePreparationV1},
    soracloud::encode_hf_shared_lease_join_provenance_payload,
    sorafs::pin_registry::StorageClass,
    transaction::{Executable, TransactionBuilder, TransactionPayload},
};
use iroha_crypto::HashOf;
use iroha_primitives::numeric::Quantity;
use norito::{
    core::{DecodeFlagsGuard, WireLayout},
    json::{self, Map, Value},
};

/// Largest request and answer, as in the desktop wallet's addon.
const MAX_BYTES: usize = 4 * 1024 * 1024;
/// Largest unsigned transaction that can be reviewed.
const MAX_PAYLOAD_BYTES: usize = 1024 * 1024;

type Answer = Result<Value, String>;

/// Answers one request. A failure is `{"error": "..."}` and never a panic.
pub fn call(request: &[u8]) -> Vec<u8> {
    let answer = catch_unwind(AssertUnwindSafe(|| answer(request)))
        .unwrap_or_else(|_| Err("the codec stopped unexpectedly".into()))
        .unwrap_or_else(|error| object([("error", Value::from(error))]));
    json::to_vec(&answer).unwrap_or_else(|_| br#"{"error":"the answer could not be written"}"#.to_vec())
}

fn answer(request: &[u8]) -> Answer {
    if request.len() > MAX_BYTES {
        return Err("the request is too large".into());
    }
    let text = std::str::from_utf8(request).map_err(text_of)?;
    let Value::Object(mut fields) = json::from_str::<Value>(text).map_err(text_of)? else {
        return Err("the request must be an object".into());
    };
    let operation = take_text(&mut fields, "op")?;
    let answer = match operation.as_str() {
        "encode_instruction" => {
            let _network = network(&mut fields)?;
            encode_instruction(take(&mut fields, "instruction")?)
        }
        "decode_instruction" => {
            let _network = network(&mut fields)?;
            let wire_id = take_text(&mut fields, "wire_id")?;
            let frame = take_bytes(&mut fields, "frame_hex")?;
            iroha_js_codec::instruction_json_from_wire_pair(&wire_id, &frame)
                .map(|instruction| object([("instruction", instruction)]))
                .map_err(text_of)
        }
        "decode_payload" => {
            let _network = network(&mut fields)?;
            decode_payload(&take_bytes(&mut fields, "payload_hex")?)
        }
        "encode_payload" => {
            let _network = network(&mut fields)?;
            encode_payload(take(&mut fields, "payload")?, take(&mut fields, "instructions")?)
        }
        "inspect_subscription_trigger" => {
            let _network = network(&mut fields)?;
            subscriptions::inspect(take(&mut fields, "action")?)
        }
        "staking_request" => {
            let _network = network(&mut fields)?;
            staking_request(take(&mut fields, "request")?)
        }
        "staking_preparation" => {
            let _network = network(&mut fields)?;
            staking_preparation(&take_bytes(&mut fields, "frame_hex")?)
        }
        "soracloud_join_provenance" => soracloud_join_provenance(take(&mut fields, "payload")?),
        _ => Err(format!("unknown operation `{operation}`")),
    }?;
    match fields.keys().next() {
        Some(extra) => Err(format!("unknown field `{extra}`")),
        None => Ok(answer),
    }
}

fn encode_instruction(value: Value) -> Answer {
    let instruction = iroha_js_codec::value_to_instruction(value).map_err(text_of)?;
    let (wire_id, frame) = framed_instruction_payload(&instruction)
        .ok_or("the instruction is not registered for transactions")?;
    Ok(object([
        ("wire_id", Value::from(wire_id.to_owned())),
        ("frame_hex", Value::from(hex::encode(&frame))),
    ]))
}

/// Builds an unsigned transaction. `payload` has every field that Torii's fee
/// quote reads except `instructions`, which are given as JSON.
fn encode_payload(payload: Value, instructions: Value) -> Answer {
    let (Value::Object(mut fields), Value::Array(instructions)) = (payload, instructions) else {
        return Err("`payload` must be an object and `instructions` a list".into());
    };
    if instructions.is_empty() || fields.contains_key("instructions") {
        return Err("`instructions` must be a list beside the payload".into());
    }
    let instructions = instructions
        .into_iter()
        .map(|value| iroha_js_codec::value_to_instruction(value).map_err(text_of))
        .collect::<Result<Vec<InstructionBox>, _>>()?;
    fields.insert(
        "instructions".to_owned(),
        json::to_value(&Executable::from(instructions)).map_err(text_of)?,
    );
    let payload = json::from_value(Value::Object(fields)).map_err(text_of)?;
    describe_payload(&TransactionBuilder::from_payload(payload).map_err(text_of)?)
}

fn decode_payload(bytes: &[u8]) -> Answer {
    if bytes.is_empty() || bytes.len() > MAX_PAYLOAD_BYTES {
        return Err("the transaction is empty or too large".into());
    }
    let _layout = DecodeFlagsGuard::enter(WireLayout::Compact.code());
    let payload: TransactionPayload =
        norito::codec::decode_bare_with_layout(bytes, WireLayout::Compact).map_err(text_of)?;
    let builder = TransactionBuilder::from_payload(payload).map_err(text_of)?;
    if payload_bytes(builder.payload())? != bytes {
        return Err("the transaction is not in its canonical form".into());
    }
    describe_payload(&builder)
}

fn payload_bytes(payload: &TransactionPayload) -> Result<Vec<u8>, String> {
    norito::codec::encode_bare_with_layout(payload, WireLayout::Compact).map_err(text_of)
}

/// Every instruction must have a JSON form, so nothing can be shown for
/// approval that the wallet does not understand.
fn describe_payload(builder: &TransactionBuilder) -> Answer {
    let payload = builder.payload();
    let Executable::Instructions(instructions) = &payload.instructions else {
        return Err("only plain instructions can be reviewed".into());
    };
    let instructions = instructions
        .iter()
        .map(|instruction| iroha_js_codec::instruction_to_json_value(instruction).map_err(text_of))
        .collect::<Result<Vec<_>, _>>()?;
    let signing_hash = HashOf::try_new_with_layout(payload, WireLayout::Compact).map_err(text_of)?;
    Ok(object([
        ("payload", json::to_value(payload).map_err(text_of)?),
        ("instructions", Value::Array(instructions)),
        ("payload_hex", Value::from(hex::encode(payload_bytes(payload)?))),
        ("signing_hash_hex", Value::from(hex::encode(signing_hash.as_ref()))),
    ]))
}

fn staking_request(value: Value) -> Answer {
    let request: PublicLanePreparationRequestV1 = json::from_value(value).map_err(text_of)?;
    let frame =
        norito::encode_canonical_with_layout(&request, WireLayout::Compact).map_err(text_of)?;
    Ok(object([("frame_hex", Value::from(hex::encode(frame)))]))
}

fn staking_preparation(frame: &[u8]) -> Answer {
    let preparation: PublicLanePreparationV1 =
        norito::decode_canonical_with_layout(frame, WireLayout::Compact).map_err(text_of)?;
    Ok(object([(
        "preparation",
        json::to_value(&preparation).map_err(text_of)?,
    )]))
}

/// The bytes a lease join's own signature covers, before its transaction.
fn soracloud_join_provenance(value: Value) -> Answer {
    let Value::Object(mut fields) = value else {
        return Err("`payload` must be an object".into());
    };
    let apartment = match take(&mut fields, "apartment_name")? {
        Value::Null => None,
        Value::String(name) => Some(name),
        _ => return Err("`apartment_name` must be text or null".into()),
    };
    let lease_term_ms = take(&mut fields, "lease_term_ms")?
        .as_u64()
        .ok_or("`lease_term_ms` must be a whole number")?;
    let storage_class = match take_text(&mut fields, "storage_class")?.as_str() {
        "Hot" => StorageClass::Hot,
        "Warm" => StorageClass::Warm,
        "Cold" => StorageClass::Cold,
        _ => return Err("`storage_class` must be Hot, Warm or Cold".into()),
    };
    let asset: AssetDefinitionId =
        json::from_value(take(&mut fields, "lease_asset_definition_id")?).map_err(text_of)?;
    let base_fee: Quantity = json::from_value(take(&mut fields, "base_fee")?).map_err(text_of)?;
    let payload = encode_hf_shared_lease_join_provenance_payload(
        &take_text(&mut fields, "repo_id")?,
        &take_text(&mut fields, "revision")?,
        &take_text(&mut fields, "service_name")?,
        apartment.as_deref(),
        storage_class,
        lease_term_ms,
        &asset,
        &base_fee,
    )
    .map_err(text_of)?;
    if let Some(extra) = fields.keys().next() {
        return Err(format!("unknown field `{extra}`"));
    }
    Ok(object([("payload_hex", Value::from(hex::encode(payload)))]))
}

// Fields

fn object<const N: usize>(entries: [(&str, Value); N]) -> Value {
    Value::Object(entries.map(|(name, value)| (name.to_owned(), value)).into_iter().collect())
}

fn text_of(error: impl std::fmt::Display) -> String {
    error.to_string()
}

fn take(fields: &mut Map, name: &str) -> Answer {
    fields.remove(name).ok_or_else(|| format!("`{name}` is missing"))
}

fn take_text(fields: &mut Map, name: &str) -> Result<String, String> {
    match take(fields, name)? {
        Value::String(text) => Ok(text),
        _ => Err(format!("`{name}` must be text")),
    }
}

fn take_bytes(fields: &mut Map, name: &str) -> Result<Vec<u8>, String> {
    hex::decode(take_text(fields, name)?).map_err(|_| format!("`{name}` must be hex"))
}

/// Account IDs are read and written for this network prefix only.
fn network(fields: &mut Map) -> Result<ChainDiscriminantGuard, String> {
    take(fields, "network_prefix")?
        .as_u64()
        .and_then(|prefix| u16::try_from(prefix).ok())
        .map(ChainDiscriminantGuard::enter)
        .ok_or_else(|| "`network_prefix` must be a 16-bit number".into())
}

// Entry points

/// Answers a request for Swift. Release the answer with [`iroha_wallet_codec_free`].
///
/// # Safety
/// `request` must be readable for `length` bytes and `answer_length` must be writable.
#[unsafe(no_mangle)]
pub unsafe extern "C" fn iroha_wallet_codec_call(
    request: *const u8,
    length: usize,
    answer_length: *mut usize,
) -> *mut u8 {
    if request.is_null() || answer_length.is_null() {
        return std::ptr::null_mut();
    }
    // SAFETY: the caller promises a readable request of this length.
    let answer = call(unsafe { slice::from_raw_parts(request, length) }).into_boxed_slice();
    // SAFETY: the caller promises a writable length, and it is not null.
    unsafe { answer_length.write(answer.len()) };
    Box::into_raw(answer).cast()
}

/// Releases an answer of [`iroha_wallet_codec_call`].
///
/// # Safety
/// `answer` and `length` must be exactly what one call returned, released once.
#[unsafe(no_mangle)]
pub unsafe extern "C" fn iroha_wallet_codec_free(answer: *mut u8, length: usize) {
    if !answer.is_null() {
        // SAFETY: the caller returns an allocation this library made.
        drop(unsafe { Box::from_raw(std::ptr::slice_from_raw_parts_mut(answer, length)) });
    }
}

/// `WalletCodecNative.call` for Android.
#[cfg(target_os = "android")]
#[unsafe(no_mangle)]
pub extern "system" fn Java_org_sora_irohawallet_live_WalletCodecNative_call<'local>(
    mut env: jni::EnvUnowned<'local>,
    _receiver: jni::objects::JObject<'local>,
    request: jni::objects::JByteArray<'local>,
) -> jni::sys::jbyteArray {
    env.with_env(|env| -> jni::errors::Result<_> {
        let request = env.convert_byte_array(&request)?;
        Ok(env.byte_array_from_slice(&call(&request))?.into_raw())
    })
    .resolve::<jni::errors::ThrowRuntimeExAndDefault>()
}
