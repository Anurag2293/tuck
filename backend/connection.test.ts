import { convexTest } from "convex-test";
import { expect, test, vi } from "vitest";
import schema from "./convex/schema";

test("only the signed-in owner can use the encrypted Notion connection", async () => {
  const t = convexTest(schema, import.meta.glob("./convex/**/*.ts"));
  const owner = t.withIdentity({ subject: "owner" });
  const other = t.withIdentity({ subject: "other" });
  vi.stubEnv("TUCK_KEY", btoa("x".repeat(32)));
  const notion = vi
    .spyOn(globalThis, "fetch")
    .mockImplementation(async () => Response.json({ results: [] }));
  const parent = "a".repeat(32);
  const token = "fake-token-for-test";
  const payload = (action: string, extra = {}) => ({
    method: "POST",
    body: JSON.stringify({ action, parent, ...extra }),
  });
  const call = payload("request", {
    method: "GET",
    path: "blocks/" + parent + "/children?page_size=100",
  });
  try {
    expect((await t.fetch("/tuck", call)).status).toBe(401);
    expect(
      (await owner.fetch("/tuck", payload("connect", { token }))).status,
    ).toBe(200);
    expect(
      await owner.fetch("/tuck", payload("status")).then((r) => r.json()),
    ).toEqual({ connected: true, parent });
    expect(
      await other.fetch("/tuck", payload("status")).then((r) => r.json()),
    ).toEqual({ connected: false });
    const refused = await other.fetch("/tuck", call);
    expect(refused.status).toBe(409);
    expect(await refused.json()).toEqual({ connected: false });
    const row = await t.run((ctx) => ctx.db.query("connections").unique());
    expect(row?.sealed.byteLength).toBeGreaterThan(token.length);
    expect((await owner.fetch("/tuck", call)).status).toBe(200);
    notion.mockResolvedValueOnce(Response.json({}, { status: 409 }));
    const collision = await owner.fetch("/tuck", call);
    expect(collision.status).toBe(409);
    expect(await collision.json()).toEqual({});
    expect((await owner.fetch("/tuck", call)).status).toBe(200);
    expect(notion).toHaveBeenLastCalledWith(
      "https://api.notion.com/v1/blocks/" + parent + "/children?page_size=100",
      expect.objectContaining({
        headers: expect.objectContaining({ Authorization: "Bearer " + token }),
      }),
    );
    expect(
      (
        await owner.fetch(
          "/tuck",
          payload("request", { path: "users", method: "GET" }),
        )
      ).status,
    ).toBe(400);
    await owner.fetch("/tuck", payload("disconnect"));
    expect((await owner.fetch("/tuck", call)).status).toBe(409);
  } finally {
    vi.restoreAllMocks();
    vi.unstubAllEnvs();
  }
});
