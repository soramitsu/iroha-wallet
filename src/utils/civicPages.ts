const MAX_CIVIC_PAGES = 10;

/**
 * Join cursor pages into one list.
 *
 * Lists are ordered by ID, not by urgency, so the first page alone could hide
 * an open vote. A review can stop once it has found its subject.
 */
export const readCivicPages = async <
  Page extends { next_cursor: string | null },
  Row,
>(
  readPage: (cursor?: string) => Promise<Page>,
  rowsOf: (page: Page) => readonly Row[],
  matches?: (row: Row) => boolean,
): Promise<{ first: Page; rows: Row[]; complete: boolean }> => {
  const first = await readPage();
  const rows = [...rowsOf(first)];
  let cursor = first.next_cursor;
  const seen = new Set<string>();
  for (let page = 1; cursor !== null && page < MAX_CIVIC_PAGES; page += 1) {
    if (matches && rows.some(matches)) break;
    if (seen.has(cursor)) {
      throw new Error("The ledger returned the same page twice.");
    }
    seen.add(cursor);
    const next = await readPage(cursor);
    rows.push(...rowsOf(next));
    cursor = next.next_cursor;
  }
  return { first, rows, complete: cursor === null };
};
