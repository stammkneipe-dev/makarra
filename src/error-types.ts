export type ErrorCode =
  | "unauthorized"
  | "forbidden"
  | "validation"
  | "not_found"
  | "conflict"
  | "internal"
  /** 426: this app build is below its platform's minimum (X-Makarra-Client). */
  | "client_outdated";

export type ErrorIssue = {
  readonly path: string;
  readonly message: string;
};

export type ErrorDetails = {
  readonly id?: string;
  readonly reason?: string;
  readonly issues?: readonly ErrorIssue[];
  /** client_outdated: the platform that was below its minimum. */
  readonly platform?: string;
  /** client_outdated: the minimum version the app must reach. */
  readonly minimum?: string;
  /** client_outdated: where to update, when the deployment configures a link. */
  readonly store_url?: string;
  /** The current revision of an endurance draft after a stale write or delete. */
  readonly revision?: number;
  /** The stored recipe version this Worker does not know. */
  readonly version?: number;
};

export type ErrorBody = {
  readonly error: {
    readonly code: ErrorCode;
    readonly message: string;
    readonly details?: ErrorDetails;
  };
};
