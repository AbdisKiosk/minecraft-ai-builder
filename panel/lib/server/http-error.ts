/** An answer other than success, with its status; `route` turns it into the response. Apart, so tests can load it without Next. */
export class HttpError extends Error {
  readonly status: number;

  constructor(status: number, message: string) {
    super(message);
    this.status = status;
  }
}
