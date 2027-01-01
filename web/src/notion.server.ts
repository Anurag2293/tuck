import { auth } from "@clerk/tanstack-react-start/server";
import {
  Client,
  isFullBlock,
  isFullPage,
  isHTTPResponseError,
} from "@notionhq/client";
import { createHash } from "node:crypto";
import type { RequestData } from "./api";
import { decode, encode, plain, titleOf } from "./blocks";
import type { JSONContent } from "@tiptap/react";

const endpoint = "https://valuable-cobra-830.convex.site/tuck";
export async function run(data: RequestData) {
  const session = await auth();
  if (!session.userId) throw Error("Sign in required");
  async function call(payload: object) {
    const jwt = await session.getToken({ template: "convex" });
    if (!jwt) throw Error("Sign in again");
    return fetch(endpoint, {
      method: "POST",
      redirect: "error",
      cache: "no-store",
      headers: {
        Authorization: "Bearer " + jwt,
        "Content-Type": "application/json",
      },
      body: JSON.stringify(payload),
    });
  }
  try {
    let action: object = { action: "status" };
    if (data.action === "disconnect") action = data;
    if (data.action === "connect") {
      const parent = data.parent
        .split(/[?#]/)[0]
        .replace(/\/$/, "")
        .match(/([a-f0-9]{8}-?(?:[a-f0-9]{4}-?){3}[a-f0-9]{12})$/i)?.[1];
      if (!parent) return { error: "Enter a Notion page URL or ID." };
      action = {
        action: "connect",
        parent: parent.replaceAll("-", "").toLowerCase(),
        token: data.token,
      };
    }
    const response = await call(action);
    if (!response.ok)
      return {
        error:
          "Cannot access the connection. Check your sign-in, Notion token and page access.",
      };
    const { parent } = (await response.json()) as { parent?: string };
    if (!parent) return { connected: false };
    const client = new Client({
      notionVersion: "2026-12-01",
      logger: () => {},
      retry: false,
      fetch: (url, init) => {
        const target = new URL(String(url));
        return call({
          action: "request",
          parent,
          path: target.pathname.slice(4) + target.search,
          method: init?.method,
          body: init?.body,
        });
      },
    });
    return await operate(client, parent, data);
  } catch (error) {
    return { error: failure(error, data.action) };
  }
}
export function failure(error: unknown, action: RequestData["action"]) {
  if (action === "save" && isHTTPResponseError(error) && error.status === 400)
    return "Notion did not accept something in this note, such as a link or a code block. Your draft is still on this device. Change it and try again.";
  return "Notion request failed. Check your connection and page permissions, then refresh before retrying.";
}
export async function operate(
  client: Client,
  parent: string,
  data: RequestData,
) {
  async function children(block_id: string) {
    const blocks = [];
    let start_cursor;
    do {
      const batch = await client.blocks.children.list({
        block_id,
        start_cursor,
      });
      for (const b of batch.results) {
        if (!isFullBlock(b)) throw Error("Incomplete page");
        blocks.push(b);
      }
      start_cursor = batch.next_cursor ?? undefined;
    } while (start_cursor);
    return blocks;
  }
  if (data.action === "list" || data.action === "connect") {
    const notes = (await children(parent)).flatMap((b) =>
      b.type === "child_page"
        ? [
            {
              id: b.id,
              title: b.child_page.title,
              updated: Date.parse(b.last_edited_time),
            },
          ]
        : [],
    );
    return { connected: true, parent, notes };
  }
  if (data.action === "disconnect") return { connected: false };
  const id = data.id;
  const page = id ? await client.pages.retrieve({ page_id: id }) : null;
  const blocks = await (async () => {
    if (!page) return [];
    if (
      !isFullPage(page) ||
      page.in_trash ||
      page.parent.type !== "page_id" ||
      page.parent.page_id.replaceAll("-", "") !== parent
    )
      throw Error("Outside Tuck");
    return children(page.id);
  })();
  const prop = page && isFullPage(page) ? page.properties.title : null;
  const title =
    prop?.type === "title" ? prop.title.map((t) => t.plain_text).join("") : "";
  const current = decode(blocks, title);
  const revision = createHash("sha256")
    .update(JSON.stringify([title, blocks]))
    .digest("hex");
  if (data.action === "open")
    return {
      body: JSON.stringify(current.doc),
      revision,
      locked: current.locked,
    };
  if (id && data.revision !== revision)
    return {
      error: "This page changed in Notion. Save a copy to keep both versions.",
    };
  if (data.action === "trash") {
    await client.pages.update({ page_id: data.id, in_trash: true });
    return { saved: true };
  }
  if (current.locked) return { error: "Edit this page in Notion." };
  const doc: JSONContent = JSON.parse(data.body);
  if (!doc.content || !plain(doc).trim() || plain(doc).length > 60000)
    return { error: "Notes must contain 1–60,000 characters." };
  const split =
    current.split &&
    doc.content[0].type === "paragraph" &&
    doc.content[0].content?.every((t) => !t.marks?.length && t.type === "text");
  const nextTitle = split
    ? plain(doc.content[0]).trim() || "Untitled"
    : titleOf(doc).trim();
  const properties = {
    title: { title: [{ type: "text" as const, text: { content: nextTitle } }] },
  };
  let next, previous;
  try {
    next = encode(doc.content.slice(split ? 1 : 0));
    previous = encode(current.doc.content.slice(current.split ? 1 : 0));
  } catch {
    return {
      error: "Flatten nested blocks or simplify formatting before syncing.",
    };
  }
  if (next.length > 100 || nextTitle.length > 1900)
    return {
      error:
        "Split this note into smaller notes for Notion (100 blocks per save).",
    };
  if (!id) {
    const created = await client.pages.create({
      parent: { page_id: parent },
      properties,
      children: next,
    });
    return { saved: true, id: created.id };
  }
  const same = (a: unknown, b: unknown) =>
    JSON.stringify(a) === JSON.stringify(b);
  let start = 0,
    end = 0;
  while (start < previous.length && same(previous[start], next[start])) start++;
  while (
    end < Math.min(previous.length, next.length) - start &&
    same(previous.at(-1 - end), next.at(-1 - end))
  )
    end++;
  const insert = next.slice(start, next.length - end);
  if (insert.length)
    await client.blocks.children.append({
      block_id: id,
      children: insert,
      position: start
        ? { type: "after_block", after_block: { id: blocks[start - 1].id } }
        : { type: "start" },
    });
  for (const b of blocks.slice(start, blocks.length - end)) {
    await new Promise((resolve) => setTimeout(resolve, 350));
    await client.blocks.delete({ block_id: b.id });
  }
  if (title !== nextTitle)
    await client.pages.update({ page_id: id, properties });
  return { saved: true, id };
}
