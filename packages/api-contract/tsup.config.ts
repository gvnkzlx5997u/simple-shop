import { defineConfig } from 'tsup'

// 双格式输出：Vite 用 ESM，Playwright(E2E) 的 CJS 转译走 require。
export default defineConfig({
  entry: ['src/index.ts', 'src/schemas/index.ts', 'src/validation/index.ts'],
  format: ['esm', 'cjs'],
  dts: true,
  clean: true,
  target: 'es2022',
  splitting: false,
  sourcemap: false,
})
