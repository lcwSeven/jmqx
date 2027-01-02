import fs from 'node:fs';
import path from 'node:path';
import {fileURLToPath} from 'node:url';
import YAML from 'yaml';

const __filename = fileURLToPath(import.meta.url);
const __dirname = path.dirname(__filename);
const websiteRoot = path.resolve(__dirname, '..');
const repoRoot = path.resolve(websiteRoot, '..');

const staticDir = path.join(websiteRoot, 'static');
const imgDir = path.join(staticDir, 'img');
const dataDir = path.join(websiteRoot, 'src', 'data');

fs.mkdirSync(imgDir, {recursive: true});
fs.mkdirSync(dataDir, {recursive: true});

const assetFiles = [
  'logo.svg',
  'architecture-dark.svg',
  'architecture-light.svg',
  'architecture-zh-dark.svg',
  'architecture-zh-light.svg',
];

for (const file of assetFiles) {
  const src = path.join(repoRoot, 'docs', 'assets', file);
  const dest = path.join(imgDir, file);
  if (!fs.existsSync(src)) {
    throw new Error(`Missing required brand/architecture asset: ${src}`);
  }
  fs.copyFileSync(src, dest);
}

const consoleSrcDir = path.join(repoRoot, 'docs', 'assets', 'console');
let consoleCount = 0;
if (fs.existsSync(consoleSrcDir)) {
  const consoleDestDir = path.join(imgDir, 'console');
  fs.mkdirSync(consoleDestDir, {recursive: true});
  for (const file of fs.readdirSync(consoleSrcDir)) {
    if (!/\.(png|jpg|jpeg|webp)$/i.test(file)) continue;
    fs.copyFileSync(path.join(consoleSrcDir, file), path.join(consoleDestDir, file));
    consoleCount += 1;
  }
}

const openApiSrc = path.join(repoRoot, 'docs', 'openapi.yaml');
if (!fs.existsSync(openApiSrc)) {
  throw new Error(`Missing OpenAPI specification: ${openApiSrc}`);
}
const openApiYaml = fs.readFileSync(openApiSrc, 'utf8');
fs.writeFileSync(path.join(staticDir, 'openapi.yaml'), openApiYaml, 'utf8');

const openApiDoc = YAML.parse(openApiYaml);
fs.writeFileSync(
  path.join(dataDir, 'openapi.json'),
  `${JSON.stringify(openApiDoc, null, 2)}\n`,
  'utf8',
);

const noJekyll = path.join(staticDir, '.nojekyll');
if (!fs.existsSync(noJekyll)) {
  fs.writeFileSync(noJekyll, '', 'utf8');
}

console.log(`Synced ${assetFiles.length} SVG assets and OpenAPI spec (${openApiDoc?.info?.version ?? 'unknown'}).`);
