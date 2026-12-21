import type { StravaConfig } from "./strava-config";

/** Stored token format: version, 96-bit IV, AES-GCM ciphertext, each part base64url. */
const VERSION = "v1";
const IV_BYTES = 12;
const SALT = "makarra/strava/token-salt/v1";
const INFO = "makarra/strava/token-key/v1";

function toBase64Url(bytes: readonly number[]): string {
  let binary = "";

  for (const byte of bytes) binary += String.fromCodePoint(byte);

  return btoa(binary).replaceAll("+", "-").replaceAll("/", "_").replaceAll("=", "");
}

function fromBase64Url(text: string): Uint8Array | undefined {
  try {
    const binary = atob(text.replaceAll("-", "+").replaceAll("_", "/"));

    return Uint8Array.from(binary, (character) => character.codePointAt(0) ?? 0);
  } catch {
    return undefined;
  }
}

const encoder = new TextEncoder();

/**
 * AES-GCM key from the dedicated token key, or from the client secret while no token key exists.
 * HKDF keeps the two inputs apart; the key never leaves as raw bytes.
 */
async function tokenKey(config: Readonly<StravaConfig>): Promise<CryptoKey> {
  const secret = config.tokenKey ?? config.clientSecret;

  const material = await crypto.subtle.importKey("raw", encoder.encode(secret), "HKDF", false, [
    "deriveKey",
  ]);

  return crypto.subtle.deriveKey(
    {
      name: "HKDF",
      hash: "SHA-256",
      salt: encoder.encode(SALT),
      info: encoder.encode(INFO),
    },
    material,
    { name: "AES-GCM", length: 256 },
    false,
    ["encrypt", "decrypt"],
  );
}

/** Encrypts one Strava token; a fresh IV makes equal tokens store as different text. */
export async function encryptStravaToken(
  config: Readonly<StravaConfig>,
  plaintext: string,
): Promise<string> {
  const iv = crypto.getRandomValues(new Uint8Array(IV_BYTES));

  const ciphertext = await crypto.subtle.encrypt(
    { name: "AES-GCM", iv },
    await tokenKey(config),
    encoder.encode(plaintext),
  );

  return [VERSION, toBase64Url([...iv]), toBase64Url([...new Uint8Array(ciphertext)])].join(".");
}

/** The plaintext, or undefined for a malformed, tampered or foreign-key value; never throws. */
export async function decryptStravaToken(
  config: Readonly<StravaConfig>,
  stored: string,
): Promise<string | undefined> {
  const [version, ivText, ciphertextText, ...rest] = stored.split(".");

  if (version !== VERSION || ivText === undefined || ciphertextText === undefined) return undefined;

  if (rest.length > 0) return undefined;

  const iv = fromBase64Url(ivText);
  const ciphertext = fromBase64Url(ciphertextText);

  if (iv === undefined || ciphertext === undefined || iv.length !== IV_BYTES) return undefined;

  try {
    const plaintext = await crypto.subtle.decrypt(
      { name: "AES-GCM", iv },
      await tokenKey(config),
      ciphertext,
    );

    return new TextDecoder().decode(plaintext);
  } catch {
    return undefined;
  }
}
