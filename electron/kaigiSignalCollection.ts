/**
 * A Kaigi signal page item the endpoint itself got wrong: an item for another
 * call, or a Torii-rendered field (transaction authority, ledger timestamp,
 * entrypoint hash) that is not canonical. The page fails as a whole.
 */
export class KaigiSignalEndpointFault extends Error {
  constructor(message: string) {
    super(message);
    this.name = "KaigiSignalEndpointFault";
  }
}

/**
 * Decode one page of Kaigi call signals for the host.
 *
 * Torii takes the signal kind, advertised host and participant, creation
 * time and sealed payload from the metadata of any transaction an allowed
 * call participant committed. One participant's malformed, foreign-kind or
 * undecryptable signal is therefore skipped, never allowed to fail the page
 * and hide every later answer. Only a {@link KaigiSignalEndpointFault} fails
 * the page.
 */
export const collectKaigiAnswerSignals = <
  Item,
  Signal extends { createdAtMs: number },
>(
  items: readonly Item[],
  decode: (item: Item) => Signal,
): Signal[] => {
  const decoded: Signal[] = [];
  for (const item of items) {
    try {
      decoded.push(decode(item));
    } catch (error) {
      if (error instanceof KaigiSignalEndpointFault) throw error;
    }
  }
  return decoded.sort((left, right) => left.createdAtMs - right.createdAtMs);
};
