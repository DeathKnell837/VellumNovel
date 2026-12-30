// Builds app/src/main/assets/plugin-libs from the pinned packages in package-lock.json.
//   npm ci --ignore-scripts && npm run build
import { build } from 'esbuild';
import { existsSync, mkdirSync, readFileSync, readdirSync, statSync, writeFileSync } from 'node:fs';
import { dirname, join, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';

const here = dirname(fileURLToPath(import.meta.url));
const out = resolve(here, '../../app/src/main/assets/plugin-libs');
mkdirSync(out, { recursive: true });

const result = await build({
  absWorkingDir: here,
  entryPoints: { libs: 'src/main.js', proto: 'src/proto.js' },
  outdir: out,
  bundle: true,
  minify: true,
  metafile: true,
  format: 'iife',
  platform: 'browser',
  mainFields: ['module', 'main'],
  target: 'es2020',
  charset: 'utf8',
  legalComments: 'none',
  alias: { 'iconv-lite': './src/iconv.js' },
  inject: ['src/buffer.js']
});

const packages = new Map();
for (const input of Object.keys(result.metafile.inputs)) {
  const match = input.match(/^(.*node_modules\/(?:@[^/]+\/)?[^/]+)\//);
  if (match) packages.set(match[1], JSON.parse(readFileSync(join(here, match[1], 'package.json'), 'utf8')));
}
const parts = [...packages].sort((a, b) => a[1].name.localeCompare(b[1].name)).map(([folder, info]) => {
  const file = readdirSync(join(here, folder)).find(name => /^licen[cs]e/i.test(name));
  const words = file ? readFileSync(join(here, folder, file), 'utf8').trim() : `Licence: ${info.license}. The package has no licence file.`;
  if (!file) console.warn(`No licence file: ${info.name}`);
  return `${info.name} ${info.version} (${info.license})\n\n${words}`;
});
for (const extra of readdirSync(join(here, 'licenses')).sort()) parts.push(readFileSync(join(here, 'licenses', extra), 'utf8').trim());
const line = '\n\n' + '-'.repeat(72) + '\n\n';
writeFileSync(join(out, 'LICENSES.txt'), 'Code in this folder comes from these projects.' + line + parts.join(line) + '\n');
for (const name of readdirSync(out)) console.log(name, statSync(join(out, name)).size);
