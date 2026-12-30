const fs = require('fs');
const path = require('path');
const https = require('https');

const ROOT = path.resolve(__dirname, '..');
const MEDIAPIPE_DIR = path.join(ROOT, 'assets', 'mediapipe');
const WASM_DEST = path.join(MEDIAPIPE_DIR, 'wasm');
const MODEL_DEST = path.join(MEDIAPIPE_DIR, 'face_landmarker.task');
const MODEL_URL =
  'https://storage.googleapis.com/mediapipe-models/face_landmarker/face_landmarker/float16/1/face_landmarker.task';

function copyDir(src, dest) {
  fs.mkdirSync(dest, { recursive: true });
  for (const entry of fs.readdirSync(src, { withFileTypes: true })) {
    const srcPath = path.join(src, entry.name);
    const destPath = path.join(dest, entry.name);
    if (entry.isDirectory()) {
      copyDir(srcPath, destPath);
    } else {
      fs.copyFileSync(srcPath, destPath);
    }
  }
}

function downloadFile(url, dest) {
  return new Promise((resolve, reject) => {
    fs.mkdirSync(path.dirname(dest), { recursive: true });
    const file = fs.createWriteStream(dest);
    const request = https.get(url, (res) => {
      if (res.statusCode >= 300 && res.statusCode < 400 && res.headers.location) {
        file.close();
        fs.unlinkSync(dest);
        return resolve(downloadFile(res.headers.location, dest));
      }
      if (res.statusCode !== 200) {
        file.close();
        fs.unlinkSync(dest);
        return reject(new Error(`Failed to download ${url}: HTTP ${res.statusCode}`));
      }
      res.pipe(file);
      file.on('finish', () => {
        file.close();
        resolve();
      });
    });
    request.on('error', (err) => {
      file.close();
      if (fs.existsSync(dest)) fs.unlinkSync(dest);
      reject(err);
    });
  });
}

async function main() {
  fs.mkdirSync(MEDIAPIPE_DIR, { recursive: true });

  // Copy MediaPipe WASM files + browser bundle locally so the packaged app works 100% offline
  const pkgRoot = path.join(ROOT, 'node_modules', '@mediapipe', 'tasks-vision');
  const wasmSrc = path.join(pkgRoot, 'wasm');
  if (fs.existsSync(wasmSrc)) {
    copyDir(wasmSrc, WASM_DEST);
    console.log('Copied MediaPipe WASM files to assets/mediapipe/wasm');
  } else {
    throw new Error('Missing @mediapipe/tasks-vision wasm directory. Run npm install first.');
  }

  const bundleSrc = path.join(pkgRoot, 'vision_bundle.mjs');
  if (fs.existsSync(bundleSrc)) {
    fs.copyFileSync(bundleSrc, path.join(MEDIAPIPE_DIR, 'vision_bundle.mjs'));
    console.log('Copied vision_bundle.mjs to assets/mediapipe');
  }

  if (!fs.existsSync(MODEL_DEST) || fs.statSync(MODEL_DEST).size < 1_000_000) {
    console.log('Downloading MediaPipe face_landmarker.task (~3.6 MB)...');
    await downloadFile(MODEL_URL, MODEL_DEST);
    console.log('Downloaded face_landmarker.task');
  } else {
    console.log('face_landmarker.task already present');
  }
}

main().catch((err) => {
  console.error(err);
  process.exit(1);
});
