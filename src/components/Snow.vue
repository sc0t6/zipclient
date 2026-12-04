<script setup lang="ts">
import { onBeforeUnmount, onMounted, ref, watch } from "vue";

const props = defineProps<{ size: number; speed: number }>();
const canvas = ref<HTMLCanvasElement | null>(null);

type Flake = { x: number; y: number; r: number; fall: number; sway: number; freq: number; phase: number; spin: number; angle: number; alpha: number; drift: number; sprite: number };

const FRAME = 1000 / 30;
const ARMS = [
  [
    [0.4, 0.3],
    [0.68, 0.2],
  ],
  [[0.52, 0.38]],
  [
    [0.28, 0.2],
    [0.52, 0.27],
    [0.76, 0.15],
  ],
];

let ctx: CanvasRenderingContext2D | null = null;
let sprites: HTMLCanvasElement[] = [];
let spriteSize = 0;
let flakes: Flake[] = [];
let width = 0;
let height = 0;
let dpr = 1;
let raf = 0;
let last = 0;
let clock = 0;
let observer: ResizeObserver | null = null;

function crystal(size: number, arms: number[][], plate: boolean) {
  const c = document.createElement("canvas");
  c.width = c.height = size;
  const g = c.getContext("2d")!;
  const r = size * 0.4;
  g.translate(size / 2, size / 2);
  g.strokeStyle = "#ffffff";
  g.lineCap = "round";
  g.lineJoin = "round";
  g.lineWidth = Math.max(1, size * 0.055);
  g.shadowColor = "rgba(190, 225, 255, 0.85)";
  g.shadowBlur = size * 0.07;
  g.beginPath();
  for (let i = 0; i < 6; i++) {
    g.moveTo(0, 0);
    g.lineTo(0, -r);
    for (const [at, len] of arms) {
      const y = -r * at;
      const l = r * len;
      g.moveTo(-l * 0.87, y - l * 0.5);
      g.lineTo(0, y);
      g.lineTo(l * 0.87, y - l * 0.5);
    }
    g.rotate(Math.PI / 3);
  }
  if (plate) {
    const h = r * 0.2;
    for (let i = 0; i <= 6; i++) {
      const a = (Math.PI / 3) * i + Math.PI / 6;
      if (i === 0) g.moveTo(Math.cos(a) * h, Math.sin(a) * h);
      else g.lineTo(Math.cos(a) * h, Math.sin(a) * h);
    }
  }
  g.stroke();
  return c;
}

function dot(size: number) {
  const c = document.createElement("canvas");
  c.width = c.height = size;
  const g = c.getContext("2d")!;
  const grad = g.createRadialGradient(size / 2, size / 2, 0, size / 2, size / 2, size / 2);
  grad.addColorStop(0, "rgba(255, 255, 255, 1)");
  grad.addColorStop(0.3, "rgba(240, 248, 255, 0.85)");
  grad.addColorStop(1, "rgba(220, 238, 255, 0)");
  g.fillStyle = grad;
  g.fillRect(0, 0, size, size);
  return c;
}

function buildSprites() {
  spriteSize = Math.max(16, Math.ceil(30 * props.size * dpr));
  sprites = [dot(Math.max(8, Math.ceil(spriteSize / 3))), crystal(spriteSize, ARMS[0], false), crystal(spriteSize, ARMS[1], true), crystal(spriteSize, ARMS[2], false)];
}

function flake(): Flake {
  const z = Math.random();
  const big = z > 0.45;
  const r = big ? 4.5 + z * z * 7.5 : 0.9 + z * 2.4;
  return {
    x: Math.random() * width,
    y: Math.random() * height,
    r,
    fall: 12 + z * z * 44 + Math.random() * 6,
    sway: 4 + Math.random() * 14 * (0.4 + z),
    freq: 0.35 + Math.random() * 0.6,
    phase: Math.random() * Math.PI * 2,
    spin: (Math.random() - 0.5) * (big ? 0.9 : 0),
    angle: Math.random() * Math.PI,
    alpha: big ? 0.45 + z * 0.4 : 0.25 + z * 0.45,
    drift: 0.35 + z * 0.65,
    sprite: big ? 1 + Math.floor(Math.random() * 3) : 0,
  };
}

function fill() {
  const want = Math.round(Math.min(170, (width * height) / 9500));
  while (flakes.length < want) flakes.push(flake());
  if (flakes.length > want) flakes.length = want;
  flakes.sort((a, b) => a.r - b.r);
}

function draw(dt: number) {
  if (!ctx || !canvas.value) return;
  clock += dt;
  const speed = props.speed;
  const size = props.size;
  const wind = (Math.sin(clock * 0.11) * 9 + Math.sin(clock * 0.037 + 1.3) * 6) * speed;
  ctx.setTransform(1, 0, 0, 1, 0, 0);
  ctx.clearRect(0, 0, canvas.value.width, canvas.value.height);
  for (const f of flakes) {
    const r = f.r * size;
    f.y += f.fall * speed * dt;
    f.x += wind * f.drift * dt;
    f.angle += f.spin * speed * dt;
    if (f.y - r * 3 > height) {
      f.y = -r * 3 - Math.random() * 40;
      f.x = Math.random() * width;
    }
    const pad = r * 3 + f.sway;
    if (f.x < -pad) f.x += width + pad * 2;
    else if (f.x > width + pad) f.x -= width + pad * 2;
    const x = f.x + Math.sin(clock * f.freq + f.phase) * f.sway;
    const img = sprites[f.sprite];
    const k = ((f.sprite ? r * 2.5 : r * 3) * dpr) / img.width;
    const cos = Math.cos(f.angle) * k;
    const sin = Math.sin(f.angle) * k;
    ctx.globalAlpha = f.alpha;
    ctx.setTransform(cos, sin, -sin, cos, x * dpr, f.y * dpr);
    ctx.drawImage(img, -img.width / 2, -img.height / 2);
  }
}

function frame(now: number) {
  raf = requestAnimationFrame(frame);
  const gap = now - last;
  if (gap < FRAME - 2) return;
  last = now;
  draw(Math.min(gap, 100) / 1000);
}

function start() {
  if (raf || document.hidden) return;
  last = performance.now();
  raf = requestAnimationFrame(frame);
}

function stop() {
  cancelAnimationFrame(raf);
  raf = 0;
}

function resize() {
  const el = canvas.value;
  if (!el) return;
  const ratio = window.devicePixelRatio || 1;
  width = el.clientWidth;
  height = el.clientHeight;
  el.width = Math.round(width * ratio);
  el.height = Math.round(height * ratio);
  if (ratio !== dpr || !sprites.length) {
    dpr = ratio;
    buildSprites();
  }
  fill();
  draw(0);
}

function onVisibility() {
  if (document.hidden) stop();
  else start();
}

watch(
  () => props.size,
  () => {
    buildSprites();
    draw(0);
  },
);

onMounted(() => {
  ctx = canvas.value!.getContext("2d");
  observer = new ResizeObserver(resize);
  observer.observe(canvas.value!);
  resize();
  document.addEventListener("visibilitychange", onVisibility);
  window.addEventListener("focus", start);
  window.addEventListener("blur", stop);
  start();
});

onBeforeUnmount(() => {
  stop();
  observer?.disconnect();
  document.removeEventListener("visibilitychange", onVisibility);
  window.removeEventListener("focus", start);
  window.removeEventListener("blur", stop);
});
</script>

<template>
  <canvas ref="canvas" class="snow" aria-hidden="true" />
</template>

<style scoped>
.snow {
  position: absolute;
  inset: 0;
  width: 100%;
  height: 100%;
  pointer-events: none;
}
</style>
