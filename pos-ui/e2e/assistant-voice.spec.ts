import { expect, test, type Page } from "@playwright/test";
import { useLocalPreviewSession } from "./fixtures/local-preview";

test("assistant settings default to English and persist response preferences", async ({ page }) => {
  await useLocalPreviewSession(page);
  await page.addInitScript(() => {
    localStorage.setItem("sf_user", JSON.stringify({
      id: "assistant-settings-user",
      name: "Assistant Settings User",
      username: "assistant-settings",
      isAdmin: true,
      roleCode: "ADMIN",
      permissions: ["ai.assistant"],
    }));
  });

  await page.route("**/api/ai/manager/daily-brief", (route) => route.fulfill({
    status: 200,
    contentType: "application/json",
    body: JSON.stringify({ code: 0, message: "ok", data: {
      id: 1, businessDate: "2026-11-30", timezone: "Australia/Melbourne", dataAsOf: null,
      dataQuality: { status: "FRESH", expectedProducts: 1, capturedProducts: 1, productCoverage: 1, observedDays: 21, gapDays: 0, invalidSnapshots: 0 },
      revision: 1, modelStatus: "TEMPLATE", summaryEn: "No exceptions.", summaryZh: "没有异常。", cards: [], createdAt: null,
    } }),
  }));

  let assistantPayload: Record<string, unknown> | null = null;
  await page.route("**/api/ai/config/client", (route) => route.fulfill({
    status: 200,
    contentType: "application/json",
    body: JSON.stringify({ code: 0, message: "ok", data: {
      enabled: true,
      assistantAvailable: true,
      transcriptionAvailable: false,
      aiTriggerKeywords: [],
    } }),
  }));
  await page.route("**/api/ai/assistant", async (route) => {
    assistantPayload = route.request().postDataJSON() as Record<string, unknown>;
    await route.fulfill({ status: 200, json: { code: 0, message: "ok", data: { answer: "Ready", intent: "qa" } } });
  });

  await page.goto("/assistant");
  await page.getByRole("button", { name: "Assistant settings" }).click();
  const dialog = page.getByRole("dialog", { name: "Settings" });
  await expect(dialog.getByRole("radio", { name: /English/ })).toHaveAttribute("aria-checked", "true");
  await expect(dialog.getByRole("radio", { name: /Standard/ })).toHaveAttribute("aria-checked", "true");
  await dialog.getByRole("radio", { name: /Detailed/ }).click();
  await page.keyboard.press("Escape");

  const composer = page.locator("[data-assistant-composer]").last();
  await composer.getByLabel("Ask Orithos AI").fill("请解释一下库存数据");
  await composer.getByRole("button", { name: "Send message" }).click();
  await expect.poll(() => assistantPayload).toMatchObject({ responseLanguage: "en", responseLength: "detailed" });

  await page.reload();
  await page.getByRole("button", { name: "Assistant settings" }).click();
  const reopened = page.getByRole("dialog", { name: "Settings" });
  await expect(reopened.getByRole("radio", { name: /English/ })).toHaveAttribute("aria-checked", "true");
  await expect(reopened.getByRole("radio", { name: /Detailed/ })).toHaveAttribute("aria-checked", "true");
});

test("daily brief groups matching issues and opens their details in a modal", async ({ page }) => {
  await page.setViewportSize({ width: 1854, height: 939 });
  await useLocalPreviewSession(page);
  await page.addInitScript(() => {
    localStorage.setItem("sf_user", JSON.stringify({
      id: "daily-brief-user",
      name: "Daily Brief User",
      username: "daily-brief",
      isAdmin: true,
      roleCode: "ADMIN",
      permissions: ["ai.assistant", "ai.manager.brief.read"],
    }));
  });
  await page.route("**/api/ai/manager/daily-brief", (route) => route.fulfill({
    status: 200,
    contentType: "application/json",
    body: JSON.stringify({ code: 0, message: "ok", data: {
      id: 10,
      businessDate: "2026-11-30",
      timezone: "Australia/Melbourne",
      dataAsOf: null,
      dataQuality: { status: "REVIEW", expectedProducts: 20, capturedProducts: 20, productCoverage: 1, observedDays: 21, gapDays: 0, invalidSnapshots: 0 },
      revision: 1,
      modelStatus: "TEMPLATE",
      summaryEn: "3 items need review.",
      summaryZh: "有 3 项需要核对。",
      createdAt: "2026-11-30T00:00:00Z",
      cards: [
        { id: "negative-1", type: "NEGATIVE_STOCK", priority: 1, titleEn: "Negative stock", titleZh: "负库存", summaryEn: "Stock count is below zero.", summaryZh: "库存小于零。", productId: 1, productName: "Product One", evidence: { onHand: -2 }, detailsHref: "/stock/replenishment", actionEn: "Review in POS", actionZh: "在 POS 中核对", requiresReview: true },
        { id: "negative-2", type: "NEGATIVE_STOCK", priority: 1, titleEn: "Negative stock", titleZh: "负库存", summaryEn: "Stock count is below zero.", summaryZh: "库存小于零。", productId: 2, productName: "Product Two", evidence: { onHand: -1 }, detailsHref: "/stock/replenishment", actionEn: "Review in POS", actionZh: "在 POS 中核对", requiresReview: true },
        { id: "quality-1", type: "INVENTORY_DATA_QUALITY", priority: 0, titleEn: "Inventory data needs review", titleZh: "库存数据需要核对", summaryEn: "Inventory coverage needs review.", summaryZh: "库存覆盖率需要核对。", productId: null, productName: null, evidence: { status: "REVIEW" }, detailsHref: "/stock/replenishment", actionEn: "Review inventory data", actionZh: "检查库存数据", requiresReview: true },
      ],
    } }),
  }));

  await page.goto("/assistant");

  // The landing keeps the brief in a header chip; the category list lives in its dialog so the
  // hero and quick actions are never pushed under the composer.
  const chip = page.getByRole("button", { name: /^Daily store brief\./ });
  await expect(chip).toContainText("3 items to review");
  await expect(chip).toContainText("2 categories");
  await expect(page.getByRole("list", { name: "Issue categories" })).toHaveCount(0);

  const firstWorkflow = page.getByRole("button", { name: /Check stock levels/ });
  await expect(firstWorkflow).toBeVisible();
  const workflowBox = await firstWorkflow.boundingBox();
  const composerBox = await page.locator("[data-assistant-composer]").last().boundingBox();
  expect(workflowBox).not.toBeNull();
  expect(composerBox).not.toBeNull();
  expect((workflowBox?.y ?? 0) + (workflowBox?.height ?? 0)).toBeLessThanOrEqual(composerBox?.y ?? 0);

  await chip.click();
  const panel = page.getByRole("dialog", { name: "Daily store brief" });
  await expect(panel).toBeVisible();
  const categories = panel.getByRole("list", { name: "Issue categories" });
  await expect(categories.getByRole("listitem")).toHaveCount(2);
  const negativeStock = categories.getByRole("button", { name: /Negative stock/ });
  await expect(negativeStock).toContainText("2");
  await expect(negativeStock).toContainText("Product One");
  await expect(negativeStock).toContainText("2 products need review");
  await expect(negativeStock).not.toContainText("Product Two");
  await negativeStock.click();

  const details = page.getByRole("dialog", { name: "Negative stock" });
  await expect(details.getByText("Product One")).toBeVisible();
  await expect(details.getByText("Product Two")).toBeVisible();
  await expect(details.getByRole("button", { name: "Resolved" })).toHaveCount(2);
  await page.keyboard.press("Escape");
  await expect(details).toHaveCount(0);

  await page.keyboard.press("Escape");
  await expect(panel).toBeHidden();
  await expect(chip).toBeFocused();
});

test("voice input stays editable and only queries after manual confirmation", async ({ page }) => {
  await useLocalPreviewSession(page);
  await page.addInitScript(() => {
    localStorage.setItem("sf_user", JSON.stringify({
      id: "voice-e2e-user",
      name: "Voice E2E User",
      username: "voice-e2e",
      isAdmin: true,
      roleCode: "ADMIN",
      permissions: ["ai.assistant"],
    }));
    Object.defineProperty(navigator, "languages", { configurable: true, value: ["zh-CN", "en-AU"] });
    Object.defineProperty(navigator, "language", { configurable: true, value: "zh-CN" });

    Object.defineProperty(navigator, "mediaDevices", {
      configurable: true,
      value: {
        getUserMedia: async () => ({ getTracks: () => [{ stop() {} }] }),
      },
    });

    class MockMediaRecorder {
      state = "inactive";
      mimeType = "audio/webm";
      ondataavailable: ((event: { data: Blob }) => void) | null = null;
      onerror: (() => void) | null = null;
      onstop: (() => void) | null = null;
      static isTypeSupported() { return true; }
      constructor() {}
      start() { this.state = "recording"; }
      stop() {
        this.state = "inactive";
        setTimeout(() => {
          this.ondataavailable?.({ data: new Blob([new Uint8Array(2048)]) });
          this.onstop?.();
        }, 0);
      }
    }
    Object.defineProperty(window, "MediaRecorder", { configurable: true, value: MockMediaRecorder });

    class MockSpeechRecognition {
      lang = "";
      interimResults = true;
      maxAlternatives = 0;
      onresult: ((event: { results: { length: number; 0: { 0: { transcript: string } } } }) => void) | null = null;
      onerror: ((event: { error: string }) => void) | null = null;
      onend: (() => void) | null = null;
      start() { (window as Window & { __voiceRecognitionLang?: string }).__voiceRecognitionLang = this.lang; }
      stop() {
        this.onresult?.({ results: { length: 1, 0: { 0: { transcript: "库存还有多少？" } } } });
        this.onend?.();
      }
    }
    Object.defineProperty(window, "SpeechRecognition", { configurable: true, value: MockSpeechRecognition });
  });

  let assistantRequests = 0;
  let transcriptionRequest = "";
  let transcriptionAttempts = 0;
  await page.route("**/api/ai/config/client", (route) => route.fulfill({
    status: 200,
    contentType: "application/json",
    body: JSON.stringify({ code: 0, message: "ok", data: {
      enabled: true,
      assistantAvailable: true,
      transcriptionAvailable: true,
      aiTriggerKeywords: [],
    } }),
  }));
  await page.route("**/api/ai/transcribe", async (route) => {
    transcriptionAttempts++;
    transcriptionRequest = route.request().postData() ?? "";
    if (transcriptionAttempts === 2) {
      await route.fulfill({ status: 200, json: { code: 0, message: "ok", data: { text: "Today's sales", lang: "en" } } });
      return;
    }
    await route.fulfill({ status: 502, json: { code: 50211, message: "Transcription unavailable" } });
  });
  await page.route("**/api/ai/assistant", async (route) => {
    assistantRequests++;
    await route.fulfill({ status: 200, json: { code: 0, message: "ok", data: { answer: "查询已接收", intent: "qa" } } });
  });

  await page.goto("/assistant");
  const composer = page.locator("[data-assistant-composer]").last();
  await expect(composer.getByRole("group", { name: "Voice input language" })).toHaveCount(0);
  await composer.getByLabel("Ask Orithos AI").fill("库存");
  await composer.getByRole("button", { name: "Voice input" }).click();
  await expect(composer.getByRole("button", { name: "Stop voice input" })).toBeEnabled();
  await composer.getByRole("button", { name: "Stop voice input" }).click();

  await expect(composer.getByRole("alert")).toBeVisible();
  expect(transcriptionRequest).not.toContain('name="lang"');
  expect(assistantRequests).toBe(0);

  await composer.getByRole("button", { name: "Use browser voice recognition" }).click();
  await expect(composer.getByRole("button", { name: "Stop voice input" })).toBeEnabled();
  await composer.getByRole("button", { name: "Stop voice input" }).click();
  const input = composer.getByLabel("Ask Orithos AI");
  await expect(input).toHaveValue("库存 库存还有多少？");
  expect(await page.evaluate(() => (window as Window & { __voiceRecognitionLang?: string }).__voiceRecognitionLang)).toBe("zh-CN");
  expect(assistantRequests).toBe(0);

  await composer.getByRole("button", { name: "Voice input" }).click();
  await composer.getByRole("button", { name: "Stop voice input" }).click();
  await expect(input).toHaveValue("库存 库存还有多少？ Today's sales");
  expect(transcriptionRequest).not.toContain('name="lang"');
  expect(assistantRequests).toBe(0);

  await input.fill("修正后的库存问题");
  await expect(composer.getByRole("button", { name: "Send message" })).toBeEnabled();
  await composer.getByRole("button", { name: "Send message" }).click();
  await expect.poll(() => assistantRequests).toBe(1);
});

test("microphone permission refusal keeps the draft and does not send a query", async ({ page }) => {
  await useLocalPreviewSession(page);
  await page.addInitScript(() => {
    localStorage.setItem("sf_user", JSON.stringify({
      id: "voice-denied-user",
      name: "Voice Denied User",
      username: "voice-denied",
      isAdmin: true,
      roleCode: "ADMIN",
      permissions: ["ai.assistant"],
    }));
    Object.defineProperty(navigator, "mediaDevices", {
      configurable: true,
      value: {
        getUserMedia: async () => { throw new DOMException("Permission denied", "NotAllowedError"); },
      },
    });
    class MockMediaRecorder {
      static isTypeSupported() { return true; }
      constructor() {}
    }
    Object.defineProperty(window, "MediaRecorder", { configurable: true, value: MockMediaRecorder });
  });

  let assistantRequests = 0;
  await page.route("**/api/ai/config/client", (route) => route.fulfill({
    status: 200,
    contentType: "application/json",
    body: JSON.stringify({ code: 0, message: "ok", data: {
      enabled: true,
      assistantAvailable: true,
      transcriptionAvailable: true,
      aiTriggerKeywords: [],
    } }),
  }));
  await page.route("**/api/ai/assistant", async (route) => {
    assistantRequests++;
    await route.fulfill({ status: 200, json: { code: 0, message: "ok", data: { answer: "查询已接收", intent: "qa" } } });
  });

  await page.goto("/assistant");
  const composer = page.locator("[data-assistant-composer]").last();
  const input = composer.getByLabel("Ask Orithos AI");
  await input.fill("保留这条查询草稿");
  await composer.getByRole("button", { name: "Voice input" }).click();

  await expect(composer.getByRole("alert")).toContainText(/permission denied/i);
  await expect(input).toHaveValue("保留这条查询草稿");
  expect(assistantRequests).toBe(0);
});

test("mobile voice input keeps its draft through a network outage and recovers on retry", async ({ page }) => {
  await page.setViewportSize({ width: 390, height: 844 });
  await useLocalPreviewSession(page);
  await page.addInitScript(() => {
    localStorage.setItem("sf_user", JSON.stringify({
      id: "voice-mobile-user",
      name: "Voice Mobile User",
      username: "voice-mobile",
      isAdmin: true,
      roleCode: "ADMIN",
      permissions: ["ai.assistant"],
    }));
    Object.defineProperty(navigator, "mediaDevices", {
      configurable: true,
      value: { getUserMedia: async () => ({ getTracks: () => [{ stop() {} }] }) },
    });
    class MockMediaRecorder {
      state = "inactive";
      mimeType = "audio/webm";
      ondataavailable: ((event: { data: Blob }) => void) | null = null;
      onerror: (() => void) | null = null;
      onstop: (() => void) | null = null;
      static isTypeSupported() { return true; }
      start() { this.state = "recording"; }
      stop() {
        this.state = "inactive";
        setTimeout(() => {
          this.ondataavailable?.({ data: new Blob([new Uint8Array(2048)]) });
          this.onstop?.();
        }, 0);
      }
    }
    Object.defineProperty(window, "MediaRecorder", { configurable: true, value: MockMediaRecorder });
  });

  let assistantRequests = 0;
  let transcriptionAttempts = 0;
  await page.route("**/api/ai/config/client", (route) => route.fulfill({
    status: 200,
    contentType: "application/json",
    body: JSON.stringify({ code: 0, message: "ok", data: {
      enabled: true,
      assistantAvailable: true,
      transcriptionAvailable: true,
      aiTriggerKeywords: [],
    } }),
  }));
  await page.route("**/api/ai/transcribe", async (route) => {
    transcriptionAttempts++;
    if (transcriptionAttempts === 1) {
      await route.abort("internetdisconnected");
      return;
    }
    await route.fulfill({ status: 200, json: { code: 0, message: "ok", data: { text: "库存查询已恢复", lang: "zh" } } });
  });
  await page.route("**/api/ai/assistant", async (route) => {
    assistantRequests++;
    await route.fulfill({ status: 200, json: { code: 0, message: "ok", data: { answer: "查询已接收", intent: "qa" } } });
  });

  await page.goto("/assistant");
  const composer = page.locator("[data-assistant-composer]").last();
  const input = composer.getByLabel("Ask Orithos AI");
  await input.fill("保留原来的库存草稿");
  await composer.getByRole("button", { name: "Voice input" }).click();
  await composer.getByRole("button", { name: "Stop voice input" }).click();
  await expect(composer.getByRole("alert")).toBeVisible();
  await expect(input).toHaveValue("保留原来的库存草稿");
  expect(assistantRequests).toBe(0);

  await composer.getByRole("button", { name: "Voice input" }).click();
  await composer.getByRole("button", { name: "Stop voice input" }).click();
  await expect(input).toHaveValue("保留原来的库存草稿 库存查询已恢复");
  expect(assistantRequests).toBe(0);
  expect(transcriptionAttempts).toBe(2);
  expect(await page.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth)).toBe(true);
});

async function installTouchVoiceMocks(page: Page, options: { holdMicrophoneGrant?: boolean } = {}) {
  await page.addInitScript(({ holdMicrophoneGrant }) => {
    localStorage.setItem("sf_user", JSON.stringify({
      id: "voice-hold-user",
      name: "Voice Hold User",
      username: "voice-hold",
      isAdmin: true,
      roleCode: "ADMIN",
      permissions: ["ai.assistant"],
    }));
    const originalMatchMedia = window.matchMedia.bind(window);
    window.matchMedia = (query: string) => {
      const result = originalMatchMedia(query);
      if (query.includes("pointer: coarse")) Object.defineProperty(result, "matches", { configurable: true, value: true });
      return result;
    };
    // A fresh visitor has not granted microphone access yet. The touch affordance
    // and the press gesture must still work while the browser is asking.
    Object.defineProperty(navigator, "permissions", {
      configurable: true,
      value: { query: async (params: { name: string }) => params.name === "microphone" ? Object.assign(new EventTarget(), { state: "prompt" }) : Promise.reject(new Error("unsupported")) },
    });
    Object.defineProperty(navigator, "mediaDevices", {
      configurable: true,
      value: {
        getUserMedia: async () => {
          if (holdMicrophoneGrant) {
            await new Promise<void>(resolve => {
              (window as unknown as { __grantMicrophone?: () => void }).__grantMicrophone = () => resolve();
            });
          }
          return { getTracks: () => [{ stop() {} }] };
        },
      },
    });
    class MockMediaRecorder {
      state = "inactive";
      mimeType = "audio/webm";
      ondataavailable: ((event: { data: Blob }) => void) | null = null;
      onerror: (() => void) | null = null;
      onstop: (() => void) | null = null;
      static isTypeSupported() { return true; }
      start() { this.state = "recording"; }
      stop() {
        this.state = "inactive";
        setTimeout(() => {
          this.ondataavailable?.({ data: new Blob([new Uint8Array(2048)]) });
          this.onstop?.();
        }, 0);
      }
    }
    Object.defineProperty(window, "MediaRecorder", { configurable: true, value: MockMediaRecorder });
  }, { holdMicrophoneGrant: options.holdMicrophoneGrant ?? false });
}

test.describe("touch hold-to-talk", () => {
  test.use({ hasTouch: true, viewport: { width: 390, height: 844 } });

  test("holding finishes on release, a short tap latches hands-free, and sliding up cancels without transcribing", async ({ page }) => {
    await useLocalPreviewSession(page);
    await installTouchVoiceMocks(page);

    let assistantRequests = 0;
    let transcriptionRequests = 0;
    const transcriptions = ["按住说完的话", "轻点开始的话"];
    await page.route("**/api/ai/config/client", (route) => route.fulfill({
      status: 200,
      contentType: "application/json",
      body: JSON.stringify({ code: 0, message: "ok", data: {
        enabled: true,
        assistantAvailable: true,
        transcriptionAvailable: true,
        aiTriggerKeywords: [],
      } }),
    }));
    await page.route("**/api/ai/transcribe", async (route) => {
      const text = transcriptions[transcriptionRequests] ?? "";
      transcriptionRequests++;
      await route.fulfill({ status: 200, json: { code: 0, message: "ok", data: { text, lang: "zh" } } });
    });
    await page.route("**/api/ai/assistant", async (route) => {
      assistantRequests++;
      await route.fulfill({ status: 200, json: { code: 0, message: "ok", data: { answer: "查询已接收", intent: "qa" } } });
    });

    await page.goto("/assistant");
    const composer = page.locator("[data-assistant-composer]").last();
    const input = composer.getByLabel("Ask Orithos AI");
    const mic = composer.locator("button[aria-pressed]");
    await expect(mic).toHaveAttribute("data-voice-pill", "true", { timeout: 15_000 });
    await expect(mic).toHaveAttribute("aria-label", "Hold to talk");
    await expect(input).toHaveAttribute("placeholder", /hold to talk/i);
    const box = await mic.boundingBox();
    expect(box).not.toBeNull();
    const x = Math.round((box?.x ?? 0) + (box?.width ?? 0) / 2);
    const y = Math.round((box?.y ?? 0) + (box?.height ?? 0) / 2);
    const cdp = await page.context().newCDPSession(page);
    const touchEvent = async (type: "touchStart" | "touchMove" | "touchEnd", atX = x, atY = y) => {
      await cdp.send("Input.dispatchTouchEvent", { type, touchPoints: type === "touchEnd" ? [] : [{ x: atX, y: atY }] });
    };

    // Hold: the mic stays open for a long pause and only sends the take when the finger lifts.
    await touchEvent("touchStart");
    await expect(composer.getByRole("status")).toContainText("release to finish");
    await page.waitForTimeout(900);
    expect(transcriptionRequests).toBe(0);
    await touchEvent("touchEnd");
    await expect(input).toHaveValue("按住说完的话");
    await expect(mic).toHaveAttribute("aria-label", "Hold to talk");
    await expect(mic).toBeEnabled();
    expect(transcriptionRequests).toBe(1);
    expect(assistantRequests).toBe(0);

    // Short tap (<300ms) latches into hands-free listening; the follow-up synthetic click must not stop it.
    await input.fill("");
    await expect(mic).toHaveAttribute("aria-label", "Hold to talk");
    await touchEvent("touchStart");
    await touchEvent("touchEnd");
    await expect(mic).toHaveAttribute("aria-label", "Tap to stop");
    await page.waitForTimeout(250);
    await expect(mic).toHaveAttribute("aria-label", "Tap to stop");
    expect(transcriptionRequests).toBe(1);
    await touchEvent("touchStart");
    await touchEvent("touchEnd");
    await expect(input).toHaveValue("轻点开始的话");
    expect(transcriptionRequests).toBe(2);

    // Slide up while holding: release cancels the take with no transcription request.
    await input.fill("");
    await expect(mic).toHaveAttribute("aria-label", "Hold to talk");
    await touchEvent("touchStart");
    await expect(composer.getByRole("status")).toContainText("release to finish");
    await touchEvent("touchMove", x, y - 96);
    await expect(mic).toHaveAttribute("aria-label", "Release to cancel");
    await expect(composer.getByRole("status")).toContainText("release to cancel");
    await touchEvent("touchEnd");
    await expect(mic).toHaveAttribute("aria-label", "Hold to talk");
    await expect(input).toHaveValue("");
    expect(transcriptionRequests).toBe(2);
    expect(assistantRequests).toBe(0);
    expect(await page.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth)).toBe(true);
  });

  test("a first press survives the microphone permission prompt and latches after an early release", async ({ page }) => {
    await useLocalPreviewSession(page);
    await installTouchVoiceMocks(page, { holdMicrophoneGrant: true });
    let transcriptionRequests = 0;
    await page.route("**/api/ai/config/client", (route) => route.fulfill({
      status: 200,
      contentType: "application/json",
      body: JSON.stringify({ code: 0, message: "ok", data: {
        enabled: true,
        assistantAvailable: true,
        transcriptionAvailable: true,
        aiTriggerKeywords: [],
      } }),
    }));
    await page.route("**/api/ai/transcribe", async (route) => {
      transcriptionRequests++;
      await route.fulfill({ status: 200, json: { code: 0, message: "ok", data: { text: "授权后说的话", lang: "zh" } } });
    });

    await page.goto("/assistant");
    const composer = page.locator("[data-assistant-composer]").last();
    const input = composer.getByLabel("Ask Orithos AI");
    const mic = composer.locator("button[aria-pressed]");
    await expect(mic).toHaveAttribute("data-voice-pill", "true", { timeout: 15_000 });
    await expect(mic).toHaveAttribute("aria-label", "Hold to talk");
    await expect(input).toHaveAttribute("placeholder", /hold to talk/i);
    const box = await mic.boundingBox();
    expect(box).not.toBeNull();
    const x = Math.round((box?.x ?? 0) + (box?.width ?? 0) / 2);
    const y = Math.round((box?.y ?? 0) + (box?.height ?? 0) / 2);
    const cdp = await page.context().newCDPSession(page);

    await cdp.send("Input.dispatchTouchEvent", { type: "touchStart", touchPoints: [{ x, y }] });
    await expect(composer.getByRole("status")).toContainText("Allow microphone access");
    await page.waitForFunction(() => typeof (window as unknown as { __grantMicrophone?: () => void }).__grantMicrophone === "function");
    // The permission bubble takes longer than the 300ms tap threshold. Releasing the
    // button while access is still pending must not turn a successful first press into
    // an immediate, empty stop; it becomes hands-free so the user can speak.
    await page.waitForTimeout(350);
    await cdp.send("Input.dispatchTouchEvent", { type: "touchEnd", touchPoints: [] });
    expect(transcriptionRequests).toBe(0);
    await page.evaluate(() => (window as unknown as { __grantMicrophone?: () => void }).__grantMicrophone?.());
    await expect(mic).toHaveAttribute("aria-label", "Tap to stop");
    await expect(composer.getByRole("status")).toContainText("tap the mic again to finish");
    await page.waitForTimeout(300);
    await expect(mic).toHaveAttribute("aria-label", "Tap to stop");
    expect(transcriptionRequests).toBe(0);

    await cdp.send("Input.dispatchTouchEvent", { type: "touchStart", touchPoints: [{ x, y }] });
    await cdp.send("Input.dispatchTouchEvent", { type: "touchEnd", touchPoints: [] });
    await expect(input).toHaveValue("授权后说的话");
    await expect(mic).toHaveAttribute("aria-label", "Hold to talk");
    expect(transcriptionRequests).toBe(1);
  });

  test("phone landing centers the hero and keeps the full touch prompt visible above the composer", async ({ page }) => {
    await useLocalPreviewSession(page);
    await installTouchVoiceMocks(page);
    await page.route("**/api/ai/config/client", (route) => route.fulfill({
      status: 200,
      contentType: "application/json",
      body: JSON.stringify({ code: 0, message: "ok", data: {
        enabled: true,
        assistantAvailable: true,
        transcriptionAvailable: true,
        aiTriggerKeywords: [],
      } }),
    }));

    for (const viewport of [{ width: 390, height: 844 }, { width: 360, height: 640 }]) {
      await page.setViewportSize(viewport);
      await page.goto("/assistant");
      const composer = page.locator("[data-assistant-composer]").last();
      const input = composer.getByLabel("Ask Orithos AI");
      const mic = composer.locator("button[aria-pressed]");
      await expect(mic).toHaveAttribute("data-voice-pill", "true", { timeout: 15_000 });
      await expect(mic).toHaveAttribute("aria-label", "Hold to talk");
      await expect(mic).toContainText("Hold to talk");
      await expect(input).toHaveAttribute("placeholder", /hold to talk/i);

      const hero = page.locator(".ai-hero");
      const title = page.locator(".ai-hero-title");
      await expect(hero).toBeVisible();
      expect(await hero.evaluate(element => getComputedStyle(element).textAlign)).toBe("center");
      expect(await title.evaluate(element => getComputedStyle(element).alignItems)).toBe("center");
      const heroBox = await hero.boundingBox();
      const nameBox = await page.locator(".ai-hero-name").boundingBox();
      expect(heroBox).not.toBeNull();
      expect(nameBox).not.toBeNull();
      if (heroBox && nameBox) {
        const heroCenter = heroBox.x + heroBox.width / 2;
        const nameCenter = nameBox.x + nameBox.width / 2;
        expect(Math.abs(heroCenter - nameCenter)).toBeLessThanOrEqual(2);
      }

      const formBox = await composer.locator("form").boundingBox();
      const lastStarterBox = await page.locator(".ai-starter").last().boundingBox();
      const inputBox = await input.boundingBox();
      const micBox = await mic.boundingBox();
      expect(formBox).not.toBeNull();
      expect(lastStarterBox).not.toBeNull();
      expect(inputBox).not.toBeNull();
      expect(micBox).not.toBeNull();
      if (formBox && lastStarterBox && inputBox && micBox) {
        expect(lastStarterBox.y + lastStarterBox.height).toBeLessThanOrEqual(formBox.y + 1);
        expect(inputBox.width).toBeGreaterThanOrEqual(260);
        expect(inputBox.y + inputBox.height).toBeLessThanOrEqual(micBox.y + 2);
        expect(micBox.width).toBeGreaterThanOrEqual(110);
      }
      const scroller = await page.locator(".ai-workspace-scroll").evaluate(element => ({
        clientHeight: element.clientHeight,
        scrollHeight: element.scrollHeight,
      }));
      expect(scroller.scrollHeight).toBeLessThanOrEqual(scroller.clientHeight + 1);
      expect(await page.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth)).toBe(true);
    }
  });
});
