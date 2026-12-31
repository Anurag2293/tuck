import { internalQuery, internalMutation } from "./_generated/server";
import { v } from "convex/values";
export const get = internalQuery({
  args: { owner: v.string() },
  handler: (ctx, { owner }) =>
    ctx.db
      .query("connections")
      .withIndex("by_owner", (q) => q.eq("owner", owner))
      .unique(),
});
export const set = internalMutation({
  args: {
    owner: v.string(),
    value: v.union(
      v.null(),
      v.object({ parent: v.string(), iv: v.bytes(), sealed: v.bytes() }),
    ),
  },
  handler: async (ctx, { owner, value }) => {
    const row = await ctx.db
      .query("connections")
      .withIndex("by_owner", (q) => q.eq("owner", owner))
      .unique();
    if (!value) {
      if (row) await ctx.db.delete(row._id);
      return;
    }
    if (row) await ctx.db.replace(row._id, { owner, ...value });
    else await ctx.db.insert("connections", { owner, ...value });
  },
});
