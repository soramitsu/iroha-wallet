/**
 * The crest drawn beside each asset and account, so a person can recognise an
 * ID they have seen before. There are only a few hundred crests and two IDs can
 * share one, so a crest is never shown without its name or ID.
 */
import { SORA_XOR_ASSET_DEFINITION_ID } from "@/utils/assetId";

const TONES = ["shu", "sakura", "fuji", "ai", "wakatake", "yamabuki"] as const;
const PETALS = [3, 5, 6, 8] as const;
const SHAPES = ["round", "sakura", "diamond", "leaf"] as const;
const CENTERS = ["dot", "ring", "open"] as const;
const FRAMES = ["thin", "thick", "none"] as const;

export interface Kamon {
  tone: (typeof TONES)[number];
  petals: (typeof PETALS)[number];
  shape: (typeof SHAPES)[number];
  center: (typeof CENTERS)[number];
  frame: (typeof FRAMES)[number];
}

/** FNV-1a, 32 bit, over the ID's UTF-8 bytes. */
const fnv1a32 = (id: string): number => {
  let hash = 0x811c9dc5;
  for (const byte of new TextEncoder().encode(id)) {
    hash = Math.imul(hash ^ byte, 0x01000193) >>> 0;
  }
  return hash;
};

export const kamonFor = (id: string): Kamon => {
  if (id === SORA_XOR_ASSET_DEFINITION_ID) {
    return {
      tone: "shu",
      petals: 5,
      shape: "sakura",
      center: "ring",
      frame: "thin",
    };
  }
  let state = fnv1a32(id) || 0x9e3779b9;
  const pick = <T>(choices: readonly T[]): T => {
    state = (state ^ (state << 13)) >>> 0;
    state = (state ^ (state >>> 17)) >>> 0;
    state = (state ^ (state << 5)) >>> 0;
    return choices[state % choices.length];
  };
  return {
    tone: pick(TONES),
    petals: pick(PETALS),
    shape: pick(SHAPES),
    center: pick(CENTERS),
    frame: pick(FRAMES),
  };
};

/** One petal pointing up from the centre of a 64 × 64 field at the origin. */
export const kamonPetalPath = ({ shape, petals }: Kamon): string => {
  const half = Math.min(10, 21.5 * Math.sin(Math.PI / petals));
  const n = (value: number) => Number(value.toFixed(3));
  switch (shape) {
    case "round": {
      const k = 0.5523;
      const [cy, ry] = [-15.5, 9.5];
      return `M0 ${cy - ry}C${n(half * k)} ${cy - ry} ${n(half)} ${n(cy - ry * k)} ${n(half)} ${cy}C${n(half)} ${n(cy + ry * k)} ${n(half * k)} ${cy + ry} 0 ${cy + ry}C${n(-half * k)} ${cy + ry} ${n(-half)} ${n(cy + ry * k)} ${n(-half)} ${cy}C${n(-half)} ${n(cy - ry * k)} ${n(-half * k)} ${cy - ry} 0 ${cy - ry}Z`;
    }
    case "sakura":
      return `M0 -6C${n(half * 1.1)} -10 ${n(half * 1.05)} -22 ${n(half * 0.42)} -25L0 -21.5L${n(-half * 0.42)} -25C${n(-half * 1.05)} -22 ${n(-half * 1.1)} -10 0 -6Z`;
    case "diamond":
      return `M0 -6L${n(half * 0.8)} -15.5L0 -25L${n(-half * 0.8)} -15.5Z`;
    case "leaf":
      return `M0 -6C${n(half * 1.15)} -12 ${n(half * 0.8)} -20 0 -26C${n(-half * 0.8)} -20 ${n(-half * 1.15)} -12 0 -6Z`;
  }
};
