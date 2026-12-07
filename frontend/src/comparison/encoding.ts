export type ColorScope = "row" | "column" | "global" | "baseline";
export type Tone = "better" | "worse" | "mid" | "none" | "missing";

/** Green → lime → gold → red. t=0 is best, t=1 is worst, over the observed min–max. */
export const HEAT_STOPS: Array<[number, number, number]> = [
  [61, 190, 140],
  [143, 196, 82],
  [224, 177, 75],
  [224, 107, 107]
];

export function metricHigherBetter(id: string, catalogHigher?: boolean): boolean {
  if (id.includes("lines")) return false;
  if (catalogHigher != null) return catalogHigher;
  return id === "success_rate" || id === "build.success" || id.includes("pass_rate") || id.includes("throughput");
}

export function unitIntervalMetric(id: string): boolean {
  return id === "success_rate" || id === "build.success" || id.includes("pass_rate");
}

export function observedRange(
  values: Array<number | null | undefined>,
  metricId?: string
): { min: number; max: number } | null {
  const nums = values.filter((item): item is number => item != null && !Number.isNaN(item));
  if (nums.length === 0) return null;
  const min = Math.min(...nums);
  const max = Math.max(...nums);
  if (min !== max) return { min, max };
  if (unitIntervalMetric(metricId ?? "")) {
    return { min: 0, max: 1 };
  }
  if (nums.length < 2) return null;
  return { min, max };
}

/** 0 = best, 1 = worst. Uses min–max of present values, not from zero — except success, which stays on 0–100% when every cell is tied. */
export function heatT(
  values: Array<number | null | undefined>,
  value: number | null | undefined,
  higherBetter: boolean,
  metricId?: string
): number | null {
  if (value == null || Number.isNaN(value)) return null;
  const range = observedRange(values, metricId);
  if (!range) return null;
  if (range.min === range.max) {
    return 0;
  }
  const t = (value - range.min) / (range.max - range.min);
  const clamped = Math.min(1, Math.max(0, t));
  return higherBetter ? 1 - clamped : clamped;
}

export function heatBand(
  values: Array<number | null | undefined>,
  value: number | null | undefined,
  higherBetter: boolean,
  metricId?: string
): 0 | 1 | 2 | 3 | null {
  const t = heatT(values, value, higherBetter, metricId);
  if (t == null) return null;
  if (t < 0.25) return 0;
  if (t < 0.5) return 1;
  if (t < 0.75) return 2;
  return 3;
}

export function heatFill(
  values: Array<number | null | undefined>,
  value: number | null | undefined,
  higherBetter: boolean,
  metricId?: string
): string | undefined {
  const t = heatT(values, value, higherBetter, metricId);
  if (t == null) return undefined;
  const [r, g, b] = lerpStops(HEAT_STOPS, t);
  return `rgb(${r}, ${g}, ${b})`;
}

export function heatGradientCss(): string {
  const colors = HEAT_STOPS.map(([r, g, b]) => `rgb(${r}, ${g}, ${b})`);
  return `linear-gradient(90deg, ${colors.join(", ")})`;
}

export function heatTickValues(
  values: Array<number | null | undefined>,
  higherBetter: boolean,
  metricId?: string
): number[] | null {
  const range = observedRange(values, metricId);
  if (!range) return null;
  if (range.min === range.max) {
    return [range.min];
  }
  return [0, 0.25, 0.5, 0.75, 1].map((s) => (
    higherBetter ? range.max - s * (range.max - range.min) : range.min + s * (range.max - range.min)
  ));
}

export function toneFor(
  values: Array<number | null | undefined>,
  value: number | null | undefined,
  higherBetter: boolean,
  metricId?: string
): Tone {
  if (value == null || Number.isNaN(value)) return "missing";
  const t = heatT(values, value, higherBetter, metricId);
  if (t == null) return "none";
  if (t < 0.25) return "better";
  if (t < 0.75) return "mid";
  return "worse";
}

function lerpStops(stops: Array<[number, number, number]>, t: number): [number, number, number] {
  const n = stops.length - 1;
  const x = t * n;
  const i = Math.min(n - 1, Math.floor(x));
  const f = x - i;
  return [
    Math.round(stops[i][0] + (stops[i + 1][0] - stops[i][0]) * f),
    Math.round(stops[i][1] + (stops[i + 1][1] - stops[i][1]) * f),
    Math.round(stops[i][2] + (stops[i + 1][2] - stops[i][2]) * f)
  ];
}

export function magnitude(values: Array<number | null | undefined>, value: number | null | undefined): number {
  if (value == null || Number.isNaN(value)) return 0;
  const nums = values.filter((item): item is number => item != null && !Number.isNaN(item));
  if (nums.length === 0) return 0;
  const max = Math.max(...nums.map(Math.abs), 1e-9);
  return Math.min(1, Math.abs(value) / max);
}
