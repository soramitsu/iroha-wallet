import {
  parseCanonicalQuantity,
  subtractCanonicalQuantities,
} from "./quantity";

export interface DisputeSplit {
  buyerAmount: string;
  sellerAmount: string;
}

/**
 * Give the buyer an amount and the seller exactly the rest, or null when the
 * amount is not a valid part of the whole. The ledger refuses any other total.
 */
export const splitForBuyer = (
  total: string,
  buyerAmount: string,
): DisputeSplit | null => {
  try {
    const sellerAmount = subtractCanonicalQuantities(
      parseCanonicalQuantity(total),
      parseCanonicalQuantity(buyerAmount),
    );
    return sellerAmount === null ? null : { buyerAmount, sellerAmount };
  } catch {
    return null;
  }
};

/**
 * Two equal parts in the precision the amount already uses, or null when there
 * are none. The asset may not allow another decimal place.
 */
export const evenSplit = (total: string): DisputeSplit | null => {
  const { mantissa, scale } = parseCanonicalQuantity(total);
  if (mantissa % 2n !== 0n) return null;
  const digits = (mantissa / 2n).toString().padStart(scale + 1, "0");
  const half = scale
    ? `${digits.slice(0, -scale)}.${digits.slice(-scale)}`.replace(
        /\.?0+$/u,
        "",
      )
    : digits;
  return splitForBuyer(total, half);
};
