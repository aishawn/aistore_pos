(() => {
  if (window.top !== window) return;
  if (window.__orithosAssistantLauncherInjected) return;
  window.__orithosAssistantLauncherInjected = true;

  const hostname = window.location.hostname.toLowerCase();
  if (hostname === "orithos.com.au" || hostname.endsWith(".orithos.com.au")) return;
  if (document.getElementById("orithos-pos-launcher-root")) return;

  const host = document.createElement("div");
  host.id = "orithos-pos-launcher-root";
  host.dataset.orithosLauncher = "true";

  const shadow = host.attachShadow({ mode: "open" });
  shadow.innerHTML = `
    <style>
      :host { all: initial; }
      .wrap {
        position: fixed;
        right: 18px;
        bottom: 18px;
        z-index: 2147483000;
        display: flex;
        flex-direction: column;
        align-items: flex-end;
        gap: 8px;
        font-family: Inter, Avenir, "Segoe UI", ui-sans-serif, system-ui, sans-serif;
        color: #20232b;
      }
      .hint {
        max-width: 270px;
        padding: 9px 12px;
        border: 1px solid #e3e7ee;
        border-radius: 10px;
        background: #ffffff;
        box-shadow: 0 10px 30px rgba(25, 42, 70, 0.16);
        color: #20232b;
        font-size: 12px;
        line-height: 1.45;
      }
      .launcher {
        appearance: none;
        -webkit-appearance: none;
        display: inline-flex;
        align-items: center;
        gap: 9px;
        min-height: 46px;
        margin: 0;
        padding: 8px 15px 8px 10px;
        border: 1px solid rgba(17, 27, 44, 0.14);
        border-radius: 999px;
        background: #ffffff;
        color: #111b2c;
        box-shadow: 0 8px 28px rgba(25, 42, 70, 0.18), 0 2px 6px rgba(25, 42, 70, 0.08);
        cursor: pointer;
        font: 600 14px/1.2 Inter, Avenir, "Segoe UI", ui-sans-serif, system-ui, sans-serif;
        letter-spacing: -0.005em;
        transition: transform 160ms ease, box-shadow 160ms ease, border-color 160ms ease;
        touch-action: manipulation;
      }
      .launcher:hover {
        transform: translateY(-1px);
        border-color: rgba(240, 90, 23, 0.42);
        box-shadow: 0 12px 32px rgba(25, 42, 70, 0.22), 0 2px 6px rgba(25, 42, 70, 0.08);
      }
      .launcher:active { transform: translateY(0) scale(0.985); }
      .launcher:focus-visible { outline: 3px solid #f05a17; outline-offset: 3px; }
      .launcher:disabled { cursor: default; opacity: 0.75; }
      .mark {
        display: inline-block;
        width: 26px;
        height: 26px;
        border: 4px solid #f05a17;
        border-radius: 50%;
        box-sizing: border-box;
        flex: none;
        background: #fff;
      }
      .label { white-space: nowrap; }
      [hidden] { display: none !important; }
      @media (prefers-reduced-motion: reduce) {
        .launcher { transition: none; }
        .launcher:hover, .launcher:active { transform: none; }
      }
    </style>
    <div class="wrap">
      <div class="hint" role="status" hidden></div>
      <button class="launcher" type="button" aria-label="Ask Orithos — open AI assistant in the side panel" title="Ask Orithos — open AI assistant in the side panel">
        <span class="mark" aria-hidden="true"></span>
        <span class="label">Ask Orithos</span>
      </button>
    </div>`;

  const wrapper = shadow.querySelector(".wrap");
  const button = shadow.querySelector(".launcher");
  const hint = shadow.querySelector(".hint");
  let hideTimer = null;

  function showHint(text) {
    hint.textContent = text || "Click the Orithos icon in Chrome's toolbar to open the assistant.";
    hint.hidden = false;
    if (hideTimer) clearTimeout(hideTimer);
    hideTimer = setTimeout(() => { hint.hidden = true; }, 6000);
  }

  function openPanel() {
    button.disabled = true;
    chrome.runtime.sendMessage({ type: "ORITHOS_OPEN_PANEL" }, (response) => {
      button.disabled = false;
      if (chrome.runtime.lastError || !response || !response.ok) {
        showHint("Click the Orithos icon in Chrome's toolbar to open the assistant.");
      }
    });
  }

  button.addEventListener("click", openPanel);
  chrome.runtime.onMessage.addListener((message) => {
    if (message && message.type === "ORITHOS_REMOVE_LAUNCHER") {
      if (hideTimer) clearTimeout(hideTimer);
      wrapper.remove();
      host.remove();
      delete window.__orithosAssistantLauncherInjected;
    }
  });

  (document.body || document.documentElement).appendChild(host);
})();
