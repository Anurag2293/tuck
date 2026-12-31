import { httpRouter } from "convex/server";
import { httpAction, env } from "./_generated/server";
import { internal } from "./_generated/api";

const http = httpRouter();
const encoder = new TextEncoder();
const json = (value: unknown, status = 200) =>
  Response.json(value, { status, headers: { "Cache-Control": "no-store" } });
async function key() {
  return crypto.subtle.importKey(
    "raw",
    Uint8Array.from(atob(env.TUCK_KEY.trim()), (c) => c.charCodeAt(0)),
    "AES-GCM",
    false,
    ["encrypt", "decrypt"],
  );
}
function notion(token: string, path: string, method: string, body?: string) {
  return fetch("https://api.notion.com/v1/" + path, {
    method,
    body,
    redirect: "error",
    headers: {
      Authorization: "Bearer " + token,
      "Notion-Version": "2026-12-01",
      "Content-Type": "application/json",
    },
  });
}
const allowed: Record<string, RegExp> = {
  GET: /^(pages\/[a-f0-9-]{32,36}|blocks\/[a-f0-9-]{32,36}\/children(\?(page_size=\d{1,3}|start_cursor=[a-f0-9-]{32,36})(&start_cursor=[a-f0-9-]{32,36})?)?)$/i,
  POST: /^(pages|search)$/,
  PATCH: /^(pages\/[a-f0-9-]{32,36}|blocks\/[a-f0-9-]{32,36}(\/children)?)$/i,
  DELETE: /^blocks\/[a-f0-9-]{32,36}$/i,
};
http.route({
  path: "/tuck",
  method: "POST",
  handler: httpAction(async (ctx, req) => {
    const user = await ctx.auth.getUserIdentity();
    if (!user) return json({}, 401);
    const owner = user.subject;
    const data = await req.json().catch(() => null);
    if (!data) return json({}, 400);
    if (data.action === "disconnect") {
      await ctx.runMutation(internal.connections.set, { owner, value: null });
      return json({ connected: false });
    }
    if (data.action === "connect") {
      const { parent, token } = data;
      if (
        typeof parent !== "string" ||
        !/^[a-f0-9]{32}$/.test(parent) ||
        typeof token !== "string" ||
        !/^[-a-zA-Z0-9_.]{10,500}$/.test(token)
      )
        return json({}, 400);
      const check = await notion(
        token,
        "blocks/" + parent + "/children?page_size=1",
        "GET",
      );
      if (!check.ok) return json({}, check.status);
      const iv = crypto.getRandomValues(new Uint8Array(12));
      const sealed = await crypto.subtle.encrypt(
        {
          name: "AES-GCM",
          iv,
          additionalData: encoder.encode(owner + ":" + parent),
        },
        await key(),
        encoder.encode(token),
      );
      await ctx.runMutation(internal.connections.set, {
        owner,
        value: { parent, iv: iv.buffer, sealed },
      });
      return json({ connected: true, parent });
    }
    const row = await ctx.runQuery(internal.connections.get, { owner });
    if (data.action === "status")
      return json(
        row ? { connected: true, parent: row.parent } : { connected: false },
      );
    if (!row || data.parent !== row.parent)
      return json({ connected: false }, 409);
    const { method, path, body } = data;
    if (
      data.action !== "request" ||
      !Object.hasOwn(allowed, method) ||
      typeof path !== "string" ||
      !allowed[method].test(path) ||
      (body != null && typeof body !== "string")
    )
      return json({}, 400);
    const raw = await crypto.subtle.decrypt(
      {
        name: "AES-GCM",
        iv: row.iv,
        additionalData: encoder.encode(owner + ":" + row.parent),
      },
      await key(),
      row.sealed,
    );
    const response = await notion(
      new TextDecoder().decode(raw),
      path,
      method,
      body ?? undefined,
    );
    if (!response.ok) return json({}, response.status);
    return new Response(response.body, {
      headers: {
        "Content-Type": "application/json",
        "Cache-Control": "no-store",
      },
    });
  }),
});
export default http;
