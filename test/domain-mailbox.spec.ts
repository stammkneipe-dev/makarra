import { describe, expect, it } from "vitest";

import { mailboxKey } from "../src/domain/mailbox";

describe("mailboxKey", () => {
  it("treats googlemail.com, dots and +tags as the same Gmail mailbox", () => {
    const key = mailboxKey("henrysachs@gmail.com");

    expect(mailboxKey("henrysachs@googlemail.com")).toBe(key);
    expect(mailboxKey("Henry.Sachs@GMail.com")).toBe(key);
    expect(mailboxKey("henry.sachs+makarra@googlemail.com")).toBe(key);
  });

  it("keeps dots and plus signs for other domains, ignoring only case and spaces", () => {
    expect(mailboxKey(" Anna.Test@GMX.de ")).toBe("anna.test@gmx.de");
    expect(mailboxKey("anna.test@gmx.de")).not.toBe(mailboxKey("annatest@gmx.de"));
    expect(mailboxKey("a+b@example.com")).not.toBe(mailboxKey("a@example.com"));
  });

  it("leaves an address without a local part alone", () => {
    expect(mailboxKey("@gmail.com")).toBe("@gmail.com");
    expect(mailboxKey("no-at-sign")).toBe("no-at-sign");
  });
});
