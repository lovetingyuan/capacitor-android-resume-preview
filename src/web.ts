import { WebPlugin } from "@capacitor/core";

import type {
  CaptureResult,
  ResumePreviewPlugin,
  ResumePreviewState,
  SetEnabledOptions,
} from "./definitions.js";

/**
 * Safe no-op implementation used on Web and iOS so apps can call ResumePreview
 * without platform guards.
 */
export class ResumePreviewNoop extends WebPlugin implements ResumePreviewPlugin {
  private enabled = false;

  async setEnabled(options: SetEnabledOptions): Promise<void> {
    this.enabled = Boolean(options?.enabled);
  }

  async invalidate(): Promise<void> {
    // No-op outside Android.
  }

  async capture(): Promise<CaptureResult> {
    return { captured: false };
  }

  async getState(): Promise<ResumePreviewState> {
    return {
      supported: false,
      enabled: this.enabled,
      hasSnapshot: false,
      showing: false,
    };
  }
}
