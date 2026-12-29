/** Strip whitespace that must never become part of a login password. */
export function stripPasswordWhitespace(value) {
  return String(value ?? "").replace(/\s+/g, "");
}

/** True when the key would insert a space-like character into the password. */
export function isPasswordSpaceKey(key) {
  return key === " " || key === "Spacebar" || key === "\u3000";
}
