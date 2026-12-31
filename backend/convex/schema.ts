import { defineSchema, defineTable } from "convex/server";
import { v } from "convex/values";
export default defineSchema({
  connections: defineTable({
    owner: v.string(),
    parent: v.string(),
    iv: v.bytes(),
    sealed: v.bytes(),
  }).index("by_owner", ["owner"]),
});
