import { defineConfig } from 'vitest/config';

export default defineConfig({
  test: {
    environment: 'happy-dom',
    globals: true,
    include: ['tv-addon/**/*.test.ts', 'tv-addon/**/*.test.tsx'],
  },
});
