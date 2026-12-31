import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { createRequire } from "node:module";
import test from "node:test";

const require = createRequire(import.meta.url);

test("ESM build exports ResumePreview with safe Web no-op behavior", async () => {
  const mod = await import("../dist/esm/index.js");
  assert.ok(mod.ResumePreview, "ResumePreview export should exist");

  const initial = await mod.ResumePreview.getState();
  assert.deepEqual(initial, {
    supported: false,
    enabled: false,
    hasSnapshot: false,
    showing: false,
  });

  await mod.ResumePreview.setEnabled({ enabled: true });
  const afterEnable = await mod.ResumePreview.getState();
  assert.equal(afterEnable.enabled, true);
  assert.equal(afterEnable.supported, false);

  const captureResult = await mod.ResumePreview.capture();
  assert.deepEqual(captureResult, { captured: false });

  await mod.ResumePreview.invalidate();
  await mod.ResumePreview.setEnabled({ enabled: false, reset: true });
  const afterDisable = await mod.ResumePreview.getState();
  assert.equal(afterDisable.enabled, false);
});

test("CJS bundle loads and exposes ResumePreview", () => {
  const cjs = require("../dist/plugin.cjs.js");
  assert.ok(cjs.ResumePreview, "CJS export should expose ResumePreview");
});

test("Type definitions augment @capacitor/cli PluginsConfig", () => {
  const dts = readFileSync(new URL("../dist/esm/definitions.d.ts", import.meta.url), "utf8");
  assert.match(dts, /declare module ['"]@capacitor\/cli['"]/);
  assert.match(dts, /ResumePreview\?: ResumePreviewConfig/);
});
