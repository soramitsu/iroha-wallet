#ifndef IROHA_WALLET_CODEC_H
#define IROHA_WALLET_CODEC_H

#include <stddef.h>
#include <stdint.h>

/// Answers one JSON request with JSON. Release the answer with
/// iroha_wallet_codec_free. Returns NULL only for a NULL argument.
uint8_t *iroha_wallet_codec_call(const uint8_t *request, size_t length, size_t *answer_length);
void iroha_wallet_codec_free(uint8_t *answer, size_t length);

#endif
