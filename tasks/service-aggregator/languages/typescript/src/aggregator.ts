export type GatherOptions = {
  timeoutMs: number;
  maxConcurrency: number;
};

export type GatherResult = {
  id: string;
  ok: boolean;
  value?: string | null;
  error?: string | null;
  cancelled: boolean;
};

export interface Backend {
  fetch(serviceId: string, signal?: AbortSignal): Promise<string>;
}

export class ServiceAggregator {
  constructor(_backend: Backend) {}

  gather(_ids: string[], _options: GatherOptions): Promise<GatherResult[]> {
    throw new Error("implement gather");
  }
}
