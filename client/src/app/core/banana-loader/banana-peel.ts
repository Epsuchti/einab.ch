/**
 * Shapes for the banana loader's peel strips.
 *
 * Every strip is one soft ribbon that bends along its length, so it can be morphed smoothly with SVG `<animate>`
 * (CSS can only rotate rigid pieces, and CSS `d` animation is not supported everywhere). We sample the strip at a
 * number of moments in the loop and let SMIL interpolate between them; all samples share the same path structure.
 *
 * The strip is described by a centre line starting at its hinge on the bottom peel. Its direction θ(s) (clockwise
 * from straight up, s = distance from the hinge) is straight while attached to the fruit; the part that has been
 * pulled off folds over outwards and hangs down, with the tip curling out a little at the end.
 */

/** Must match `$cycle` in banana-loader.component.scss. */
export const BANANA_CYCLE_SECONDS = 7;

/** Where the right strip (with the stem) and the left strip start and finish peeling, as a fraction of the loop. */
const RIGHT_PEEL = { start: 0.12, end: 0.235 };
const LEFT_PEEL = { start: 0.24, end: 0.355 };
/** After a strip is off it swings a little before it settles. */
const SETTLE = 0.06;

const HINGE = { x: 68, y: 84 };
const LENGTH = 72;
const WIDTH = 16;
const SAMPLES = 22;
const MIRROR_X = 60;

interface StripPose {
  /** 0 = closed around the fruit, 1 = completely pulled off. */
  peeled: number;
  /** How far the free part has folded over, in degrees. */
  fold: number;
  /** Outward curl of the tip once the strip hangs, in degrees. */
  curl: number;
}

interface Point {
  x: number;
  y: number;
}

export interface StripAnimation {
  /** Closed shape, used as the static `d`. */
  closed: string;
  values: string;
  veinClosed: string;
  veinValues: string;
  keyTimes: string;
}

export interface PeelAnimation {
  dur: string;
  right: StripAnimation & { stemClosed: string; stemValues: string };
  left: StripAnimation;
}

const smoothstep = (x: number): number => {
  const t = Math.min(1, Math.max(0, x));
  return t * t * (3 - 2 * t);
};

const easeInOut = (x: number): number => {
  const t = Math.min(1, Math.max(0, x));
  return t < 0.5 ? 4 * t * t * t : 1 - Math.pow(-2 * t + 2, 3) / 2;
};

const DEG = Math.PI / 180;

/** Pose of a strip at loop time `t` for a peel that runs from `start` to `end`. */
function poseAt(t: number, start: number, end: number): StripPose {
  if (t <= start) {
    return { peeled: 0, fold: 0, curl: 0 };
  }
  const progress = Math.min(1, (t - start) / (end - start));
  const peeled = easeInOut(progress);
  // The free end folds over almost straight away (the stem snaps), then gravity takes it down.
  let fold = 172 * smoothstep(progress / 0.3);
  let curl = 26 * smoothstep((progress - 0.55) / 0.45);
  if (t > end) {
    // Damped swing after letting go.
    const k = Math.min(1, (t - end) / SETTLE);
    const swing = Math.exp(-4 * k) * Math.cos(k * Math.PI * 2.2);
    fold = 158 + 14 * swing;
    curl = 22 + 4 * swing;
  }
  return { peeled, fold, curl };
}

/** Direction of the centre line at distance s from the hinge, for the right strip. */
function angleAt(s: number, pose: StripPose): number {
  // Closed: the strip follows the banana and leans in towards the tip.
  const closedLean = -30 * smoothstep((s - 34) / 38) * (1 - pose.peeled);
  const attached = (1 - pose.peeled) * LENGTH;
  const fold = pose.fold * smoothstep((s - attached) / 16);
  const curl = -pose.curl * smoothstep((s - (LENGTH - 26)) / 26);
  return closedLean + fold + curl;
}

/** Half-width of the strip at distance s: full width along the fruit, rounded off at the tip like a dome. */
function halfWidthAt(s: number): number {
  const dome = (s - LENGTH * 0.5) / (LENGTH * 0.5);
  const w = dome <= 0 ? WIDTH : WIDTH * Math.sqrt(Math.max(0, 1 - dome * dome));
  return Math.max(0.6, w / 2);
}

function centreLine(pose: StripPose): { points: Point[]; angles: number[] } {
  const points: Point[] = [];
  const angles: number[] = [];
  const step = LENGTH / (SAMPLES - 1);
  let x = HINGE.x;
  let y = HINGE.y;
  for (let i = 0; i < SAMPLES; i++) {
    const s = i * step;
    const a = angleAt(s, pose) * DEG;
    points.push({ x, y });
    angles.push(a);
    // Integrate with the angle in the middle of the next step for a smoother curve.
    const mid = angleAt(s + step / 2, pose) * DEG;
    x += Math.sin(mid) * step;
    y -= Math.cos(mid) * step;
  }
  return { points, angles };
}

const fmt = (n: number): string => (Math.round(n * 10) / 10).toString();

const mirror = (p: Point, mirrored: boolean): Point => (mirrored ? { x: 2 * MIRROR_X - p.x, y: p.y } : p);

/** Smooth path through the points (quadratic curves through the midpoints); same command structure for every pose. */
function smoothPath(points: Point[], closed: boolean): string {
  const mid = (a: Point, b: Point): Point => ({ x: (a.x + b.x) / 2, y: (a.y + b.y) / 2 });
  let d = `M${fmt(points[0].x)} ${fmt(points[0].y)}`;
  const first = mid(points[0], points[1]);
  d += ` L${fmt(first.x)} ${fmt(first.y)}`;
  for (let i = 1; i < points.length - 1; i++) {
    const m = mid(points[i], points[i + 1]);
    d += ` Q${fmt(points[i].x)} ${fmt(points[i].y)} ${fmt(m.x)} ${fmt(m.y)}`;
  }
  const last = points[points.length - 1];
  d += ` L${fmt(last.x)} ${fmt(last.y)}`;
  return closed ? `${d} Z` : d;
}

function outline(pose: StripPose, mirrored: boolean): string {
  const { points, angles } = centreLine(pose);
  const outer: Point[] = [];
  const inner: Point[] = [];
  points.forEach((p, i) => {
    const w = halfWidthAt((i * LENGTH) / (SAMPLES - 1));
    const nx = Math.cos(angles[i]);
    const ny = Math.sin(angles[i]);
    outer.push(mirror({ x: p.x + nx * w, y: p.y + ny * w }, mirrored));
    inner.push(mirror({ x: p.x - nx * w, y: p.y - ny * w }, mirrored));
  });
  return smoothPath([...outer, ...inner.reverse()], true);
}

function vein(pose: StripPose, mirrored: boolean): string {
  const { points, angles } = centreLine(pose);
  const from = 2;
  const to = SAMPLES - 5;
  const line: Point[] = [];
  for (let i = from; i <= to; i++) {
    const w = halfWidthAt((i * LENGTH) / (SAMPLES - 1)) * 0.25;
    line.push(mirror({ x: points[i].x + Math.cos(angles[i]) * w, y: points[i].y + Math.sin(angles[i]) * w }, mirrored));
  }
  return smoothPath(line, false);
}

function stem(pose: StripPose): string {
  const { points, angles } = centreLine(pose);
  const tip = points[SAMPLES - 1];
  const a = angles[SAMPLES - 1];
  const dir = { x: Math.sin(a), y: -Math.cos(a) };
  const n = { x: Math.cos(a), y: Math.sin(a) };
  const base = { x: tip.x - dir.x * 2, y: tip.y - dir.y * 2 };
  const end = { x: tip.x + dir.x * 7, y: tip.y + dir.y * 7 };
  const corner = (p: Point, side: number, w: number): string => `${fmt(p.x + n.x * w * side)} ${fmt(p.y + n.y * w * side)}`;
  return `M${corner(base, -1, 3)} L${corner(end, -1, 2.4)} L${corner(end, 1, 2.4)} L${corner(base, 1, 3)} Z`;
}

function sampleTimes(start: number, end: number): number[] {
  const times = [0, start];
  const until = end + SETTLE;
  const count = 26;
  for (let i = 1; i <= count; i++) {
    times.push(start + ((until - start) * i) / count);
  }
  times.push(1);
  return times;
}

function strip(poses: StripPose[], times: number[], mirrored: boolean): StripAnimation {
  return {
    closed: outline(poses[0], mirrored),
    values: poses.map((p) => outline(p, mirrored)).join(';'),
    veinClosed: vein(poses[0], mirrored),
    veinValues: poses.map((p) => vein(p, mirrored)).join(';'),
    keyTimes: times.map((t) => (Math.round(t * 10000) / 10000).toString()).join(';')
  };
}

export function buildPeelAnimation(): PeelAnimation {
  const rightTimes = sampleTimes(RIGHT_PEEL.start, RIGHT_PEEL.end);
  const rightPoses = rightTimes.map((t) => poseAt(t, RIGHT_PEEL.start, RIGHT_PEEL.end));
  const leftTimes = sampleTimes(LEFT_PEEL.start, LEFT_PEEL.end);
  const leftPoses = leftTimes.map((t) => poseAt(t, LEFT_PEEL.start, LEFT_PEEL.end));
  return {
    dur: `${BANANA_CYCLE_SECONDS}s`,
    right: {
      ...strip(rightPoses, rightTimes, false),
      stemClosed: stem(rightPoses[0]),
      stemValues: rightPoses.map(stem).join(';')
    },
    left: strip(leftPoses, leftTimes, true)
  };
}
