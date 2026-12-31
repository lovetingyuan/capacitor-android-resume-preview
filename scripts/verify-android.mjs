import { execFileSync } from 'node:child_process';
import { dirname, join, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';

const root = resolve(dirname(fileURLToPath(import.meta.url)), '..');
const androidDir = join(root, 'android');
const isWindows = process.platform === 'win32';

const args = ['clean', 'assembleDebug', 'assembleRelease', 'testDebugUnitTest'];

if (isWindows) {
  execFileSync(process.env.ComSpec ?? 'cmd.exe', ['/d', '/c', 'gradlew.bat', ...args], {
    cwd: androidDir,
    stdio: 'inherit',
  });
} else {
  execFileSync('./gradlew', args, {
    cwd: androidDir,
    stdio: 'inherit',
  });
}
