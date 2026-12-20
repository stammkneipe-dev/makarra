import { env } from "cloudflare:workers";
import { expect, it } from "vitest";
import { adminAccounts } from "../src/db/admin-accounts";
import { userToken } from "./training-flow";

it("lists only date, email and display name, newest first", async () => {
  await userToken("admin-list-a");
  await userToken("admin-list-b");

  const accounts = await adminAccounts(env.DB);

  expect(accounts.length).toBeGreaterThanOrEqual(2);

  for (const account of accounts)
    expect(Object.keys(account).toSorted()).toEqual(["created_at", "display_name", "email"]);

  const dates = accounts.map((account) => account.created_at);
  expect(dates).toEqual(dates.toSorted().toReversed());
});
