// Renders the real wallet UI in a browser with sample data, for design work:
//   npm run preview:ui
// Nothing here is part of the Electron app or its bundles.
import { resolve } from "node:path";
import { defineConfig, type Plugin } from "vite";
import vue from "@vitejs/plugin-vue";
import {
  buildIrohaSdkAliases,
  resolveCurrentIrohaSdkRoot,
} from "../scripts/iroha-sdk-current.mjs";
import {
  buildIrohaConnectWidgetAliases,
  resolveCurrentIrohaConnectWidgetRoot,
} from "../scripts/iroha-connect-widget-current.mjs";

const projectRoot = resolve(__dirname, "..");
const sampleBridge = resolve(__dirname, "sampleBridge.ts");

const injectSampleBridge: Plugin = {
  name: "wallet-ui-preview-bridge",
  transformIndexHtml: {
    order: "pre",
    handler: (html) =>
      html.replace(
        '<script type="module" src="/main.ts"></script>',
        `<script type="module" src="/@fs${sampleBridge}"></script>\n    <script type="module" src="/main.ts"></script>`,
      ),
  },
};

export default defineConfig({
  root: resolve(projectRoot, "src"),
  publicDir: false,
  cacheDir: resolve(projectRoot, "node_modules/.vite-ui-preview"),
  plugins: [injectSampleBridge, vue()],
  resolve: {
    alias: [
      { find: /^@\//u, replacement: `${resolve(projectRoot, "src")}/` },
      {
        find: /^buffer$/u,
        replacement: resolve(projectRoot, "node_modules/buffer/index.js"),
      },
      ...buildIrohaSdkAliases(resolveCurrentIrohaSdkRoot({ projectRoot })),
      ...buildIrohaConnectWidgetAliases(
        resolveCurrentIrohaConnectWidgetRoot({ projectRoot }),
      ),
    ],
  },
  server: {
    port: 5199,
    strictPort: true,
    fs: { allow: [resolve(projectRoot, "..")] },
  },
});
