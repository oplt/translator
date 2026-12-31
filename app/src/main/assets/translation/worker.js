"use strict";

// Bergamot model setup follows Mozilla's worker API (MPL-2.0).
const ready = new Promise((resolve, reject) => {
    self.Module = { onRuntimeInitialized: resolve, onAbort: reject };
    importScripts("bergamot-translator-worker.js");
});

async function memoryFor(file, alignment) {
    const response = await fetch("/model/" + file);
    if (!response.ok) throw new Error("Missing translation model file");
    const bytes = new Uint8Array(await response.arrayBuffer());
    const memory = new Module.AlignedMemory(bytes.byteLength, alignment);
    memory.getByteArrayView().set(bytes);
    return memory;
}

async function loadModel() {
    await ready;
    const weights = await memoryFor("model", 256);
    const shortlist = await memoryFor("lex", 64);
    const vocab = await memoryFor("vocab", 64);
    const vocabs = new Module.AlignedMemoryList();
    try {
        vocabs.push_back(vocab);
        const config = `beam-size: 1
normalize: 1.0
max-length-break: 128
mini-batch-words: 1024
workspace: 128
max-length-factor: 2.0
skip-cost: true
cpu-threads: 0
quiet: true
quiet-translation: true
gemm-precision: int8shiftAlphaAll
`;
        const model = new Module.TranslationModel(config, weights, shortlist, vocabs, null);
        return { model, service: new Module.BlockingService({ cacheSize: 0 }) };
    } finally {
        vocabs.delete();
        vocab.delete();
        shortlist.delete();
        weights.delete();
    }
}

let loaded;
self.onmessage = async ({ data: text }) => {
    try {
        const { model, service } = await (loaded ??= loadModel());
        if (text === null) {
            postMessage({ text: "" });
            return;
        }
        const input = new Module.VectorString();
        const options = new Module.VectorResponseOptions();
        try {
            input.push_back(text);
            const results = service.translate(model, input, options);
            try {
                const result = results.get(0);
                try {
                    postMessage({ text: result.getTranslatedText() });
                } finally {
                    result.delete();
                }
            } finally {
                results.delete();
            }
        } finally {
            options.delete();
            input.delete();
        }
    } catch {
        postMessage({ text: null });
    }
};
