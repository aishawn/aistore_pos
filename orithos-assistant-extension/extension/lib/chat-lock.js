export const CHAT_LOCK_PREFIX = "orithos.chat.turn.v1:";

export function chatLockName(store) {
  return `${CHAT_LOCK_PREFIX}${store || "unknown"}`;
}

/**
 * Coordinates every side panel opened on the same store. Chrome shares Web
 * Locks between same-origin extension pages, so closing a panel releases the
 * lock while an answer is still running on the server. When the API is
 * unavailable (older engines/tests), the single-panel flow still works.
 */
export async function withChatLock(store, callback, {
  ifAvailable = true,
  lockManager = globalThis.navigator?.locks,
} = {}) {
  if (!lockManager || typeof lockManager.request !== "function") {
    return { acquired: true, value: await callback() };
  }
  let acquired = false;
  let value;
  await lockManager.request(
    chatLockName(store),
    ifAvailable ? { ifAvailable: true } : {},
    async (lock) => {
      if (!lock) return;
      acquired = true;
      value = await callback();
    },
  );
  return { acquired, value };
}
