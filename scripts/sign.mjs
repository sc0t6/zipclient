import { execFileSync } from "node:child_process";
import { createHash } from "node:crypto";
import fs from "node:fs";
import path from "node:path";

const file = process.argv[2];
const mode = process.env.ZIP_SIGN_MODE;
const dir = process.env.ZIP_SIGN_DIR;
const name = path.basename(file ?? "");

if (!file || !mode || !dir || /-setup\.exe$|\.msi$|\.dll$/i.test(name)) process.exit(0);

const hash = createHash("sha256").update(fs.readFileSync(file)).digest("hex");
const stored = path.join(dir, `${hash}.exe`);

if (mode === "collect") {
  fs.mkdirSync(dir, { recursive: true });
  fs.copyFileSync(file, stored);
  console.log(`Queued ${name} for signing`);
} else if (fs.existsSync(stored)) {
  fs.copyFileSync(stored, file);
  console.log(`Signed ${name}`);
} else {
  const status = execFileSync("powershell", ["-NoProfile", "-Command", "(Get-AuthenticodeSignature -LiteralPath $env:ZIP_SIGN_FILE).Status"], {
    env: { ...process.env, ZIP_SIGN_FILE: file },
    encoding: "utf8",
  }).trim();
  if (status !== "Valid") console.log(`::warning::${name} has no signed copy and stays unsigned`);
}
