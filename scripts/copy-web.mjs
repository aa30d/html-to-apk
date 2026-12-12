import { cpSync, mkdirSync, rmSync } from 'node:fs';
const dest = 'android/app/src/main/assets/ui';
rmSync(dest, { recursive: true, force: true }); mkdirSync(dest, { recursive: true });
cpSync('dist', dest, { recursive: true });
