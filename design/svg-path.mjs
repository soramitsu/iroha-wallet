/** Rewrites any SVG path with absolute M, L, C and Z only, which every platform can draw. */
const ARITY = { M: 2, L: 2, H: 1, V: 1, C: 6, S: 4, Q: 4, T: 2, A: 7, Z: 0 };

const tokenise = (d) => {
  // Arc flags may be packed together ("a2 2 0 012-2"), so arcs are read by hand.
  const out = [];
  let index = 0;
  let command = null;
  const number = () => {
    const match = /^[\s,]*([-+]?(?:\d+\.?\d*|\.\d+)(?:e[-+]?\d+)?)/i.exec(d.slice(index));
    if (!match) throw new Error(`Bad path near ${d.slice(index)}`);
    index += match[0].length;
    return Number(match[1]);
  };
  const flag = () => {
    const match = /^[\s,]*([01])/.exec(d.slice(index));
    if (!match) throw new Error(`Bad arc flag near ${d.slice(index)}`);
    index += match[0].length;
    return Number(match[1]);
  };
  while (/\S/.test(d.slice(index))) {
    const letter = /^[\s,]*([MmLlHhVvCcSsQqTtAaZz])/.exec(d.slice(index));
    if (letter) {
      index += letter[0].length;
      command = letter[1];
    } else if (command === "M") command = "L";
    else if (command === "m") command = "l";
    else if (!command || /z/i.test(command)) throw new Error(`Bad path: ${d}`);
    const kind = command.toUpperCase();
    const values =
      kind === "A"
        ? [number(), number(), number(), flag(), flag(), number(), number()]
        : Array.from({ length: ARITY[kind] }, number);
    out.push([command, values]);
  }
  return out;
};

/** One arc as cubic segments, following the SVG implementation notes. */
const arcToCubics = (x1, y1, rx, ry, rotation, large, sweep, x2, y2) => {
  if (rx === 0 || ry === 0) return [[x1, y1, x2, y2, x2, y2]];
  const phi = (rotation * Math.PI) / 180;
  const [cos, sin] = [Math.cos(phi), Math.sin(phi)];
  const [dx, dy] = [(x1 - x2) / 2, (y1 - y2) / 2];
  const x = cos * dx + sin * dy;
  const y = -sin * dx + cos * dy;
  let [a, b] = [Math.abs(rx), Math.abs(ry)];
  const scale = (x * x) / (a * a) + (y * y) / (b * b);
  if (scale > 1) {
    a *= Math.sqrt(scale);
    b *= Math.sqrt(scale);
  }
  const top = a * a * b * b - a * a * y * y - b * b * x * x;
  const factor =
    (large === sweep ? -1 : 1) * Math.sqrt(Math.max(0, top / (a * a * y * y + b * b * x * x)));
  const [cxp, cyp] = [(factor * a * y) / b, (-factor * b * x) / a];
  const cx = cos * cxp - sin * cyp + (x1 + x2) / 2;
  const cy = sin * cxp + cos * cyp + (y1 + y2) / 2;
  const start = Math.atan2((y - cyp) / b, (x - cxp) / a);
  let delta = Math.atan2((-y - cyp) / b, (-x - cxp) / a) - start;
  if (sweep && delta < 0) delta += 2 * Math.PI;
  if (!sweep && delta > 0) delta -= 2 * Math.PI;
  const count = Math.max(1, Math.ceil(Math.abs(delta) / (Math.PI / 2) - 1e-9));
  const step = delta / count;
  const k = (4 / 3) * Math.tan(step / 4);
  const point = (px, py) => [cos * a * px - sin * b * py + cx, sin * a * px + cos * b * py + cy];
  return Array.from({ length: count }, (_, index) => {
    const from = start + index * step;
    const to = from + step;
    return [
      ...point(Math.cos(from) - k * Math.sin(from), Math.sin(from) + k * Math.cos(from)),
      ...point(Math.cos(to) + k * Math.sin(to), Math.sin(to) - k * Math.cos(to)),
      ...point(Math.cos(to), Math.sin(to)),
    ];
  });
};

export const normalisePath = (d) => {
  let [x, y, startX, startY] = [0, 0, 0, 0];
  let control = null;
  const out = [];
  const emit = (letter, values = []) =>
    out.push(letter + values.map((value) => Number(value.toFixed(3)) + 0).join(" "));
  const cubic = (values) => {
    emit("C", values);
    [x, y] = values.slice(4);
    control = values.slice(2, 4);
  };
  for (const [command, raw] of tokenise(d)) {
    const kind = command.toUpperCase();
    const relative = command !== kind;
    const at = (index) => raw[index] + (relative ? (index % 2 === 0 ? x : y) : 0);
    if (kind === "Z") {
      emit("Z");
      [x, y, control] = [startX, startY, null];
    } else if (kind === "M" || kind === "L") {
      [x, y] = [at(0), at(1)];
      if (kind === "M") [startX, startY] = [x, y];
      emit(kind, [x, y]);
      control = null;
    } else if (kind === "H" || kind === "V") {
      if (kind === "H") x = raw[0] + (relative ? x : 0);
      else y = raw[0] + (relative ? y : 0);
      emit("L", [x, y]);
      control = null;
    } else if (kind === "C") {
      cubic([0, 1, 2, 3, 4, 5].map(at));
    } else if (kind === "S") {
      const first = control ? [2 * x - control[0], 2 * y - control[1]] : [x, y];
      cubic([...first, ...[0, 1, 2, 3].map(at)]);
    } else if (kind === "A") {
      const [ex, ey] = [raw[5] + (relative ? x : 0), raw[6] + (relative ? y : 0)];
      for (const segment of arcToCubics(x, y, raw[0], raw[1], raw[2], raw[3], raw[4], ex, ey)) {
        cubic(segment);
      }
      [x, y, control] = [ex, ey, null];
    } else {
      throw new Error(`Unsupported path command ${command}`);
    }
  }
  return out.join("");
};
