/**
 * The mailbox an address delivers to, for matching one person across sign-in providers (ADR-015).
 * Case never matters. Gmail also ignores dots and a "+tag" in the local part, and googlemail.com is
 * the same domain as gmail.com, so Access may know "Henry.Sachs@gmail.com" where Google reports
 * "henrysachs@googlemail.com". Other domains keep their local part as is: dots and plus signs can
 * mean different mailboxes there.
 */
export function mailboxKey(email: string): string {
  const lower = email.trim().toLowerCase();
  const at = lower.lastIndexOf("@");

  if (at <= 0) return lower;

  const local = lower.slice(0, at);
  const domain = lower.slice(at + 1);

  if (domain !== "gmail.com" && domain !== "googlemail.com") return lower;

  const [beforeTag = local] = local.split("+");

  return beforeTag.replaceAll(".", "") + "@gmail.com";
}
