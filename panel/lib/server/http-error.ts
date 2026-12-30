/** An answer other than success, with its status; `route` turns it into the response. Apart, so tests can load it without Next. */
export class HttpError extends Error {
  readonly status: number;
  /** Seconds, for a 429's Retry-After. */
  readonly retryAfter?: number;

  constructor(status: number, message: string, retryAfter?: number) {
    super(message);
    this.status = status;
    this.retryAfter = retryAfter;
  }
}
