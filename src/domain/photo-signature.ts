import type { PhotoContentType } from "../photo-types";

/** Enough leading bytes to tell JPEG, PNG, and WebP apart. */
export const PHOTO_SIGNATURE_BYTES = 12;

/** Byte value per offset; undefined offsets are not checked (the WebP RIFF size field). */
type Signature = readonly (number | undefined)[];

const SIGNATURES: Readonly<Record<PhotoContentType, Signature>> = {
  "image/jpeg": [0xff, 0xd8, 0xff],
  "image/png": [0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a],
  // RIFF, four size bytes, WEBP.
  "image/webp": [
    0x52,
    0x49,
    0x46,
    0x46,
    undefined,
    undefined,
    undefined,
    undefined,
    0x57,
    0x45,
    0x42,
    0x50,
  ],
};

/** True when the leading bytes are the magic number of the declared type. */
export function matchesSignature(head: readonly number[], contentType: PhotoContentType): boolean {
  return SIGNATURES[contentType].every((byte, index) => byte === undefined || head[index] === byte);
}
