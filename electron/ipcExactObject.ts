export type ExactIpcObjectSchema = Readonly<{
  label: string;
  required: readonly string[];
  optional?: readonly string[];
}>;

const hasOwn = (value: object, key: PropertyKey): boolean =>
  Object.prototype.hasOwnProperty.call(value, key);

/**
 * Copy one DTO that crossed IPC after proving it is a plain, exact-key data
 * object. The copy prevents a caller from validating one shape and then
 * reading a subsequently mutated set of fields.
 */
export const requireExactIpcObject = <T extends object>(
  value: unknown,
  schema: ExactIpcObjectSchema,
): Readonly<T> => {
  let prototype: object | null;
  try {
    prototype =
      value !== null && typeof value === "object"
        ? Object.getPrototypeOf(value)
        : null;
  } catch {
    throw new Error(`${schema.label} must be an exact object.`);
  }
  if (
    value === null ||
    typeof value !== "object" ||
    Array.isArray(value) ||
    (prototype !== Object.prototype && prototype !== null)
  ) {
    throw new Error(`${schema.label} must be an exact object.`);
  }

  const allowed = new Set([...schema.required, ...(schema.optional ?? [])]);
  const enumerableOwnKeys: string[] = [];
  try {
    // An oversized object fails after at most one more field than the schema
    // permits, without materializing every attacker-controlled key.
    for (const key in value as object) {
      if (!hasOwn(value as object, key)) continue;
      if (!allowed.has(key) || enumerableOwnKeys.length >= allowed.size) {
        throw new Error(`${schema.label} has an unsupported shape.`);
      }
      enumerableOwnKeys.push(key);
    }
  } catch {
    throw new Error(`${schema.label} has an unsupported shape.`);
  }
  if (Object.getOwnPropertySymbols(value as object).length !== 0) {
    throw new Error(`${schema.label} must contain only named fields.`);
  }
  if (
    schema.required.some((key) => !hasOwn(value, key)) ||
    enumerableOwnKeys.length < schema.required.length
  ) {
    throw new Error(`${schema.label} has an unsupported shape.`);
  }

  const snapshot: Record<string, unknown> = {};
  for (const key of allowed) {
    let descriptor: PropertyDescriptor | undefined;
    try {
      descriptor = Object.getOwnPropertyDescriptor(value, key);
    } catch {
      throw new Error(`${schema.label} has an unsupported shape.`);
    }
    if (!descriptor) continue;
    if (
      !descriptor.enumerable ||
      !("value" in descriptor) ||
      descriptor.value === undefined
    ) {
      throw new Error(`${schema.label} has an unsupported shape.`);
    }
    snapshot[key] = descriptor.value;
  }
  return Object.freeze(snapshot) as Readonly<T>;
};
