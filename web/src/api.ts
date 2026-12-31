import { createServerFn } from "@tanstack/react-start";
import { z } from "zod";
const page = { id: z.string().uuid() };
const request = z.discriminatedUnion("action", [
  z.object({
    action: z.literal("connect"),
    token: z.string().trim().min(10).max(500),
    parent: z.string().max(2000),
  }),
  z.object({ action: z.literal("disconnect") }),
  z.object({ action: z.literal("list") }),
  z.object({ action: z.literal("open"), ...page }),
  z.object({ action: z.literal("trash"), ...page, revision: z.string() }),
  z.object({
    action: z.literal("save"),
    id: page.id.optional(),
    revision: z.string().optional(),
    body: z.string().max(2000000),
  }),
]);
export type RequestData = z.infer<typeof request>;
export const sync = createServerFn({ method: "POST" })
  .validator(request)
  .handler(async ({ data }) => {
    const { run } = await import("./notion.server");
    return run(data);
  });
