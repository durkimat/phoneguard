// Renders the Phone Guard boot animation to PNG frames and packs bootanimation.zip.
//   node render.mjs OUTDIR            (needs Playwright with Chromium: `npm i playwright` somewhere on NODE_PATH, and ImageMagick `convert`, `zip`)
// Output: OUTDIR/part0 (the intro, played once: 12 s), OUTDIR/part1 (the breeze and the light, repeated until the phone has started: 6.8 s),
//         OUTDIR/desc.txt, OUTDIR/logo-still.png (the finished logo, for the boot logo partition) and OUTDIR/bootanimation.zip (stored, not compressed, as Android needs).
import { chromium } from "playwright";
import { mkdirSync, rmSync, writeFileSync, readdirSync } from "node:fs";
import { execFileSync } from "node:child_process";
import { fileURLToPath } from "node:url";
import { dirname, join } from "node:path";
const out = process.argv[2]; if (!out) { console.error("usage: node render.mjs OUTDIR"); process.exit(2); }
const here = dirname(fileURLToPath(import.meta.url)), FPS = 15, INTRO = 12, LOOP = 6.8, BG = "#0a1018";
rmSync(out, { recursive: true, force: true }); mkdirSync(join(out, "part0"), { recursive: true }); mkdirSync(join(out, "part1"), { recursive: true });
const b = await chromium.launch({ executablePath: process.env.CHROME || undefined }); const p = await b.newPage({ viewport: { width: 480, height: 640 } });
await p.goto("file://" + join(here, "index.html")); await p.waitForTimeout(600);
const shot = async (dir, i, t) => { await p.evaluate((t) => draw(t), t); const f = join(out, dir, String(i).padStart(4, "0") + ".png"); await p.screenshot({ path: f }); execFileSync("convert", [f, "-colors", "192", "-dither", "FloydSteinberg", "PNG8:" + f]); };
const n0 = Math.round(INTRO * FPS), n1 = Math.round(LOOP * FPS);
for (let i = 0; i < n0; i++) await shot("part0", i, i / FPS);
for (let i = 0; i < n1; i++) await shot("part1", i, INTRO + (i * LOOP) / n1);   // n1 frames cover exactly one LOOP, so the last frame is followed by the first with no seam
await p.evaluate(() => { window.NOSHEEN = true; draw(13); }); await p.screenshot({ path: join(out, "logo-still.png") });
await b.close();
writeFileSync(join(out, "desc.txt"), `480 640 ${FPS}\np 1 0 part0\nf 0 0 part1 15 ${BG}\n`);
execFileSync("zip", ["-0", "-qr", "bootanimation.zip", "desc.txt", "part0", "part1"], { cwd: out });
console.log(`part0 ${readdirSync(join(out, "part0")).length} frames, part1 ${readdirSync(join(out, "part1")).length} frames; zip written`);
