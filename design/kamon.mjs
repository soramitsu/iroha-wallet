/**
 * Reference for the crest drawn beside each asset and account.
 *
 * A crest helps people recognise an ID they have seen before. There are only a
 * few hundred of them, so two IDs can share one: a crest never stands in for
 * the ID and must never be shown without it.
 *
 * Every platform ports this file. design/kamon-vectors.json keeps them equal.
 */
export const KAMON_TONES = ["shu", "sakura", "fuji", "ai", "wakatake", "yamabuki"];
export const KAMON_PETALS = [3, 5, 6, 8];
export const KAMON_SHAPES = ["round", "sakura", "diamond", "leaf"];
export const KAMON_CENTERS = ["dot", "ring", "open"];
export const KAMON_FRAMES = ["thin", "thick", "none"];
export const XOR_ASSET_DEFINITION_ID = "6TEAJqbb8oEPmLncoNiMRbLEK6tw";

/** FNV-1a, 32 bit, over the ID's UTF-8 bytes. */
export const fnv1a32 = (id) => {
  let hash = 0x811c9dc5;
  for (const byte of new TextEncoder().encode(id)) {
    hash = Math.imul(hash ^ byte, 0x01000193) >>> 0;
  }
  return hash >>> 0;
};

/** @returns {{ tone: string, petals: number, shape: string, center: string, frame: string }} */
export const kamonFor = (id) => {
  if (id === XOR_ASSET_DEFINITION_ID) {
    return { tone: "shu", petals: 5, shape: "sakura", center: "ring", frame: "thin" };
  }
  let state = fnv1a32(id) || 0x9e3779b9;
  const pick = (choices) => {
    // xorshift32
    state = (state ^ (state << 13)) >>> 0;
    state = (state ^ (state >>> 17)) >>> 0;
    state = (state ^ (state << 5)) >>> 0;
    return choices[state % choices.length];
  };
  return {
    tone: pick(KAMON_TONES),
    petals: pick(KAMON_PETALS),
    shape: pick(KAMON_SHAPES),
    center: pick(KAMON_CENTERS),
    frame: pick(KAMON_FRAMES),
  };
};

/**
 * One petal pointing up, on a 64 × 64 field whose centre is the origin. Rotate
 * it by 360 / petals for the others.
 */
export const petalPath = (shape, petals) => {
  const half = Math.min(10, 21.5 * Math.sin(Math.PI / petals));
  const n = (value) => Number(value.toFixed(3));
  if (shape === "round") {
    const k = 0.5523;
    const [cy, ry] = [-15.5, 9.5];
    return `M0 ${cy - ry}C${n(half * k)} ${cy - ry} ${n(half)} ${n(cy - ry * k)} ${n(half)} ${cy}C${n(half)} ${n(cy + ry * k)} ${n(half * k)} ${cy + ry} 0 ${cy + ry}C${n(-half * k)} ${cy + ry} ${n(-half)} ${n(cy + ry * k)} ${n(-half)} ${cy}C${n(-half)} ${n(cy - ry * k)} ${n(-half * k)} ${cy - ry} 0 ${cy - ry}Z`;
  }
  if (shape === "sakura") {
    return `M0 -6C${n(half * 1.1)} -10 ${n(half * 1.05)} -22 ${n(half * 0.42)} -25L0 -21.5L${n(-half * 0.42)} -25C${n(-half * 1.05)} -22 ${n(-half * 1.1)} -10 0 -6Z`;
  }
  if (shape === "diamond") {
    return `M0 -6L${n(half * 0.8)} -15.5L0 -25L${n(-half * 0.8)} -15.5Z`;
  }
  return `M0 -6C${n(half * 1.15)} -12 ${n(half * 0.8)} -20 0 -26C${n(-half * 0.8)} -20 ${n(-half * 1.15)} -12 0 -6Z`;
};
