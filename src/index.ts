import { registerPlugin } from "@capacitor/core";

import type { ResumePreviewPlugin } from "./definitions.js";

const loadNoop = () => import("./web.js").then((m) => new m.ResumePreviewNoop());

const ResumePreview = registerPlugin<ResumePreviewPlugin>("ResumePreview", {
  web: loadNoop,
  ios: loadNoop,
});

export type * from "./definitions.js";
export { ResumePreview };
