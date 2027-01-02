export interface KV {
  get(key: string): Promise<string | null>;
  put(key: string, value: string, options?: { expirationTtl?: number }): Promise<void>;
}

export interface Env {
  FEEDBACK_KV: KV;
  SCREENSHOTS_ENABLED?: string;
  SCREENSHOTS?: Pick<R2Bucket, "put" | "head">;
  SCREENSHOT_SIGNING_SECRET?: string;
  IMAGES?: ImagesBinding;
  APP_REGISTRY_JSON: string;
  ALLOW_UNATTESTED_DEV?: string;
  FEEDBACK_DISABLED?: string;
  GITHUB_APP_ID: string;
  GITHUB_APP_INSTALLATION_ID: string;
  GITHUB_APP_PRIVATE_KEY_PEM: string;
}

export interface Deps {
  fetch: (input: string, init?: RequestInit) => Promise<Response>;
  now: () => number;
}
