import { spawnSync } from 'node:child_process';
import { dirname, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';

const scriptsDir = dirname(fileURLToPath(import.meta.url));
const viteBin = resolve(scriptsDir, '..', 'node_modules', 'vite', 'bin', 'vite.js');
const major = Number.parseInt(process.versions.node.split('.')[0], 10);

const args = [];
const env = { ...process.env };
if (major < 20) {
  // Node 18 needs global webcrypto enabled for workbox-build's serialize-javascript v7 worker.
  args.push('--experimental-global-webcrypto');
  env.NODE_OPTIONS = [env.NODE_OPTIONS, '--experimental-global-webcrypto']
    .filter(Boolean)
    .join(' ');
}
args.push(viteBin, 'build');

const result = spawnSync(process.execPath, args, { stdio: 'inherit', env });
process.exit(result.status ?? 1);
