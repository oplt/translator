"use strict";

const worker = new Worker("worker.js");
worker.onmessage = ({ data }) => CaptionBridge.complete(data.text ?? null);
worker.onerror = () => CaptionBridge.complete(null);
window.translateCaption = text => worker.postMessage(text);
CaptionBridge.ready();
