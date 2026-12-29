/**
 * Login passwords must not contain whitespace (spaces, full-width spaces,
 * tabs, etc.). Strip it on every change so paste and browser autofill are
 * covered too, not just typed spaces.
 */
export function stripPasswordWhitespace(value: string): string {
  return value.replace(/\s+/g, "");
}

/** True when the key would insert a space-like character into the password. */
export function isPasswordSpaceKey(key: string): boolean {
  return key === " " || key === "Spacebar" || key === "\u3000";
}
