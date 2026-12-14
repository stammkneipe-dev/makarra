export type ErrorCode =
  | "unauthorized"
  | "forbidden"
  | "validation"
  | "not_found"
  | "conflict"
  | "internal"
  /** 426: this app build is below the platform's minimum (X-Makarra-Client). */
  | "client_outdated";

export type ErrorBody = {
  error: {
    code: ErrorCode;
    message: string;
    details?: {
      id?: string;
      reason?: string;
      issues?: { path: string; message: string }[];
      /** client_outdated: the platform that was below its minimum. */
      platform?: string;
      /** client_outdated: the minimum version the app must reach. */
      minimum?: string;
      /** client_outdated: where to update, when the deployment configures a link. */
      store_url?: string;
    };
  };
};
