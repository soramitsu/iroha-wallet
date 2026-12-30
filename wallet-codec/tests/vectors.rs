//! The codec must give the bytes the desktop wallet signs, and read them back.

use iroha_wallet_codec::call;
use norito::json::{self, Value};

fn ask(request: &str) -> Value {
    json::from_str(std::str::from_utf8(&call(request.as_bytes())).expect("text")).expect("JSON")
}

fn text<'a>(value: &'a Value, name: &str) -> &'a str {
    value.get(name).and_then(Value::as_str).unwrap_or_else(|| panic!("{name} in {value:?}"))
}

#[test]
fn encodes_and_reads_back_every_wallet_instruction() {
    let path = concat!(env!("CARGO_MANIFEST_DIR"), "/../design/instruction-vectors.json");
    let file: Value = json::from_str(&std::fs::read_to_string(path).expect("vectors")).expect("JSON");
    let Some(Value::Object(instructions)) = file.get("instructions") else { panic!("instructions") };
    assert!(instructions.len() > 20);
    for (name, vector) in instructions {
        let instruction = json::to_string(vector.get("json").expect("json")).expect("text");
        let encoded = ask(&format!(
            r#"{{"op":"encode_instruction","network_prefix":369,"instruction":{instruction}}}"#
        ));
        assert_eq!(encoded.get("error"), None, "{name}");
        assert_eq!(text(&encoded, "wire_id"), text(vector, "wireId"), "{name}");
        assert_eq!(text(&encoded, "frame_hex"), text(vector, "frameHex"), "{name}");
        let decoded = ask(&format!(
            r#"{{"op":"decode_instruction","network_prefix":369,"wire_id":"{}","frame_hex":"{}"}}"#,
            text(vector, "wireId"),
            text(vector, "frameHex"),
        ));
        assert_eq!(decoded.get("error"), None, "{name}");
        assert!(decoded.get("instruction").is_some(), "{name}");
    }
}

#[test]
fn staking_frames_match_the_sdk_fixture() {
    let path = concat!(
        env!("CARGO_MANIFEST_DIR"),
        "/../iroha/fixtures/validator_staking/preparation_v1.tsv"
    );
    let fixtures = std::fs::read_to_string(path).expect("SDK fixture");
    let frame = fixtures
        .lines()
        .find_map(|line| line.strip_prefix("prepare_bond_response\t"))
        .and_then(|rest| rest.split('\t').next())
        .expect("bond response");
    let answer = ask(&format!(
        r#"{{"op":"staking_preparation","network_prefix":369,"frame_hex":"{frame}"}}"#
    ));
    let preparation = answer.get("preparation").unwrap_or_else(|| panic!("{answer:?}"));
    let request = json::to_string(preparation.get("request").expect("request")).expect("text");
    // Accounts are shown for the network that was asked for, not for a default one.
    assert!(request.contains("\"test") && !request.contains("\"sora"), "{request}");
    let encoded = ask(&format!(
        r#"{{"op":"staking_request","network_prefix":369,"request":{request}}}"#
    ));
    assert!(text(&encoded, "frame_hex").starts_with(&hex::encode("NRT0")));
}

#[test]
fn a_payload_reads_back_as_it_was_written() {
    let account = "testQｹﾕRｽﾓaﾍdXﾖXBwﾈﾇiPgSrｾｳhﾖﾁhgﾅﾚvﾀｱｴ33ﾙﾆﾔｺsｾNy5dﾁ2ｳJｽwｺﾎpfｼdW7VF8WY";
    let network = "hash:CC62233AC63EC4131207A35C28B84D5FB22F0C954BD7B2D0F2EDC50541117121";
    let checksum = |body: &str| {
        // CRC-16/CCITT-FALSE over "hash:" and the digits, as every hash literal has.
        body.bytes().fold(0xffff_u16, |crc, byte| {
            (0..8).fold(crc ^ (u16::from(byte) << 8), |crc, _| {
                if crc & 0x8000 == 0 { crc << 1 } else { (crc << 1) ^ 0x1021 }
            })
        })
    };
    let network = format!("{network}#{:04X}", checksum(network));
    let payload = format!(
        r#"{{"domain":{{"kind":"network","value":"{network}"}},"authority":"{account}",
        "creation_time_ms":1798000000000,"time_to_live_ms":300000,"nonce":7,
        "fee_payment":{{"payer":"authority","value":{{"charge_limits":[],"gas_limit":null}}}},
        "metadata":{{"kaigi_signal":{{"sealed":"text"}}}},"attachments":null}}"#
    );
    let encoded = ask(&format!(
        r#"{{"op":"encode_payload","network_prefix":369,"payload":{payload},
        "instructions":[{{"RegisterCitizen":{{"owner":"{account}","amount":"10"}}}}]}}"#
    ));
    assert_eq!(encoded.get("error"), None);
    let written: Value = json::from_str(&payload).expect("JSON");
    let read = encoded.get("payload").expect("payload");
    assert_eq!(read.get("metadata"), written.get("metadata"));
    let decoded = ask(&format!(
        r#"{{"op":"decode_payload","network_prefix":369,"payload_hex":"{}"}}"#,
        text(&encoded, "payload_hex")
    ));
    assert_eq!(encoded, decoded);
    assert_eq!(text(&decoded, "signing_hash_hex").len(), 64);
}

/// The desktop wallet writes these bytes itself, so it is held to the same file.
#[test]
fn a_lease_join_signature_covers_a_whole_frame() {
    let path = concat!(env!("CARGO_MANIFEST_DIR"), "/../design/provenance-vectors.json");
    let vectors: Value =
        json::from_str(&std::fs::read_to_string(path).expect("vectors")).expect("JSON");
    let joins = vectors.get("lease_joins").and_then(Value::as_array).expect("lease_joins");
    assert!(!joins.is_empty());
    for join in joins {
        let payload = json::to_json(join.get("payload").expect("payload")).expect("JSON");
        let answer =
            ask(&format!(r#"{{"op":"soracloud_join_provenance","payload":{payload}}}"#));
        assert_eq!(answer.get("error"), None);
        assert_eq!(text(&answer, "payload_hex"), text(join, "payload_hex"));
    }
}

/// Torii reads a lease join's storage class with this type.
#[test]
fn a_lease_storage_class_is_a_tagged_object() {
    use iroha_data_model::sorafs::pin_registry::StorageClass;
    assert_eq!(
        json::from_str::<StorageClass>(r#"{"type":"Warm","value":null}"#).expect("tagged"),
        StorageClass::Warm
    );
    assert!(json::from_str::<StorageClass>(r#""warm""#).is_err());
}

#[test]
fn refuses_what_it_does_not_understand() {
    for request in [
        "",
        "[]",
        r#"{"op":"sign"}"#,
        r#"{"op":"encode_instruction","network_prefix":369}"#,
        r#"{"op":"encode_instruction","network_prefix":70000,"instruction":{}}"#,
        r#"{"op":"encode_instruction","network_prefix":369,"instruction":{"Nothing":{}}}"#,
        r#"{"op":"decode_instruction","network_prefix":369,"wire_id":"nothing","frame_hex":"00"}"#,
        r#"{"op":"decode_payload","network_prefix":369,"payload_hex":"00"}"#,
        r#"{"op":"staking_preparation","frame_hex":"00"}"#,
        r#"{"op":"staking_preparation","network_prefix":369,"frame_hex":"zz"}"#,
        r#"{"op":"decode_payload","network_prefix":369,"payload_hex":"00","more":1}"#,
        r#"{"op":"soracloud_join_provenance","payload":{"repo_id":"a/b"}}"#,
    ] {
        assert!(!text(&ask(request), "error").is_empty(), "{request}");
    }
}
