import { readdirSync, readFileSync, statSync, writeFileSync } from 'node:fs'
import { extname, join, resolve } from 'node:path'
import { gzipSync } from 'node:zlib'

const DIST_DIR = resolve(process.cwd(), 'dist')
const TARGET_EXTS = new Set(['.js', '.css', '.html', '.svg', '.json'])
const MIN_BYTES = 256

function walk(dir, out = []) {
  for (const name of readdirSync(dir)) {
    const full = join(dir, name)
    const st = statSync(full)
    if (st.isDirectory()) {
      walk(full, out)
    } else if (TARGET_EXTS.has(extname(name).toLowerCase()) && st.size >= MIN_BYTES) {
      out.push(full)
    }
  }
  return out
}

const files = walk(DIST_DIR)
let rawTotal = 0
let gzTotal = 0
let count = 0

for (const file of files) {
  const raw = readFileSync(file)
  const gz = gzipSync(raw, { level: 9 })
  rawTotal += raw.length
  if (gz.length < raw.length) {
    writeFileSync(`${file}.gz`, gz)
    gzTotal += gz.length
    count += 1
  } else {
    gzTotal += raw.length
  }
}

const pct = rawTotal > 0 ? ((1 - gzTotal / rawTotal) * 100).toFixed(1) : '0.0'
console.log(
  `precompress: ${String(count)}/${String(files.length)} files gzipped (${String(rawTotal)} -> ${String(gzTotal)} B, -${pct}%)`,
)
