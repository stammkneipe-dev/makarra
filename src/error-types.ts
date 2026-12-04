export type ErrorCode =
  | "unauthorized"
  | "forbidden"
  | "validation"
  | "not_found"
  | "conflict"
  | "internal";

export type ErrorBody = {
  error: {
    code: ErrorCode;
    message: string;
    details?: {
      id?: string;
      reason?: string;
      issues?: { path: string; message: string }[];
    };
  };
};
