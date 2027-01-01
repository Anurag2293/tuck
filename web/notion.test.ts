import { test } from "node:test";
import assert from "node:assert/strict";
import { Client } from "@notionhq/client";
import { failure, operate } from "./src/notion.server";
import { encode, decode, titleOf } from "./src/blocks";
const parent = "a".repeat(32);
const id = "11111111-1111-4111-8111-111111111111";
function fixture() {
  const client = new Client({ auth: "fixture", retry: false });
  const writes: unknown[] = [];
  const lines = ["Hello", "World"].map((plain_text, i) => ({
    id: "line" + i,
    object: "block",
    type: "paragraph",
    paragraph: {
      rich_text: [{ type: "text", plain_text, annotations: { bold: true } }],
    },
  }));
  Object.assign(client.pages, {
    retrieve: async () => ({
      object: "page",
      url: "fixture",
      id,
      parent: { type: "page_id", page_id: parent },
      properties: {
        title: { type: "title", title: [{ plain_text: "Hello" }] },
      },
    }),
    create: async (data: unknown) => {
      writes.push(data);
      return { id };
    },
    update: async (data: unknown) => writes.push(data),
  });
  Object.assign(client.blocks.children, {
    list: async () => ({ results: lines }),
    append: async (data: unknown) => writes.push(data),
  });
  Object.assign(client.blocks, {
    delete: async (data: unknown) => writes.push(data),
  });
  return { client, writes, lines };
}
test("edits replace only changed blocks, reject stale revisions, and enforce the configured parent", async () => {
  const { client, writes, lines } = fixture();
  const page = await operate(client, parent, { action: "open", id });
  assert("body" in page && page.body);
  const doc = JSON.parse(page.body);
  assert.equal(doc.content.length, 2);
  assert.equal(doc.content[0].content[0].marks[0].type, "bold");
  const edit = {
    action: "save" as const,
    id,
    revision: page.revision,
    body: page.body.replace("World", "Tomorrow"),
  };
  await operate(client, parent, edit);
  assert.equal(writes.length, 2);
  assert.deepEqual(writes[1], { block_id: "line1" });
  await assert.rejects(operate(client, "b".repeat(32), edit));
  lines[0].paragraph.rich_text[0].plain_text = "Concurrent edit";
  const conflict = await operate(client, parent, edit);
  assert("error" in conflict);
  assert.equal(writes.length, 2);
});
test("creates a child page with Android title and task formatting", async () => {
  const { client, writes } = fixture();
  const doc = {
    type: "doc",
    content: [
      {
        type: "taskList",
        content: [
          {
            type: "taskItem",
            attrs: { checked: true },
            content: [
              { type: "paragraph", content: [{ type: "text", text: "Done" }] },
            ],
          },
        ],
      },
    ],
  };
  assert.equal(titleOf(doc), "Done");
  await operate(client, parent, { action: "save", body: JSON.stringify(doc) });
  assert.deepEqual(writes, [
    {
      parent: { page_id: parent },
      properties: {
        title: { title: [{ type: "text", text: { content: "Done" } }] },
      },
      children: [
        {
          type: "to_do",
          to_do: {
            checked: true,
            rich_text: [
              {
                type: "text",
                text: { content: "Done", link: undefined },
                annotations: {},
              },
            ],
          },
        },
      ],
    },
  ]);
});
test("unsupported pages stay read only and nested blocks do not silently flatten", () => {
  assert(decode([{ type: "image", image: {} } as never], "Photo").locked);
  assert.throws(() =>
    encode([
      {
        type: "taskList",
        content: [{ content: [{ type: "paragraph" }, { type: "bulletList" }] }],
      },
    ]),
  );
});
test("all four heading levels survive a round trip through Notion", () => {
  const nodes = [1, 2, 3, 4].map((level) => ({
    type: "heading",
    attrs: { level },
    content: [{ type: "text", text: "Level " + level, marks: [] }],
  }));
  const blocks = encode(nodes);
  assert.deepEqual(
    blocks.map((b) => b.type),
    ["heading_1", "heading_2", "heading_3", "heading_4"],
  );
  const remote = nodes.map((n, i) => ({
    type: blocks[i].type,
    [blocks[i].type!]: {
      rich_text: [
        { type: "text", plain_text: n.content[0].text, annotations: {} },
      ],
    },
  }));
  const { doc, locked } = decode(remote as never, "Level 1");
  assert.equal(locked, false);
  assert.deepEqual(doc.content, nodes);
});
test("underlined text can be saved and comes back underlined", () => {
  const nodes = [
    {
      type: "paragraph",
      attrs: undefined,
      content: [
        { type: "text", text: "Read this", marks: [{ type: "underline" }] },
      ],
    },
  ];
  const [block] = encode(nodes) as unknown as {
    type: string;
    paragraph: { rich_text: { annotations: object }[] };
  }[];
  const [{ annotations }] = block.paragraph.rich_text;
  assert.deepEqual(annotations, { underline: true });
  const remote = {
    type: "paragraph",
    paragraph: {
      rich_text: [{ type: "text", plain_text: "Read this", annotations }],
    },
  };
  assert.deepEqual(decode([remote] as never, "Read this").doc.content, nodes);
});
test("a quote with several lines is saved as one quote block per line", () => {
  const line = (text: string) => ({
    type: "paragraph",
    content: [{ type: "text", text }],
  });
  const blocks = encode([
    { type: "blockquote", content: [line("First"), line("Second")] },
  ]) as unknown as {
    type: string;
    quote: { rich_text: { text: { content: string } }[] };
  }[];
  assert.deepEqual(
    blocks.map((b) => [b.type, b.quote.rich_text[0].text.content]),
    [
      ["quote", "First"],
      ["quote", "Second"],
    ],
  );
});
test("code blocks keep a language Notion accepts, whatever the pasted one was called", () => {
  const sent = (language?: string | null) => {
    const [block] = encode([
      {
        type: "codeBlock",
        attrs: { language },
        content: [{ type: "text", text: "x" }],
      },
    ]);
    return (block as { code: { language: string } }).code.language;
  };
  assert.equal(sent("cpp"), "c++");
  assert.equal(sent("TS"), "typescript");
  assert.equal(sent("c++"), "c++");
  assert.equal(sent("java/c/c++/c#"), "java/c/c++/c#");
  for (const other of ["brainfuck", "constructor", "", null, undefined])
    assert.equal(sent(other), "plain text");
});
test("a note Notion refuses is not reported as a connection problem", async () => {
  const attempt = async (status: number) => {
    const client = new Client({
      auth: "fixture",
      retry: false,
      logger: () => {},
      fetch: async () => Response.json({}, { status }),
    });
    const body = JSON.stringify({
      type: "doc",
      content: [
        { type: "paragraph", content: [{ type: "text", text: "Hello" }] },
      ],
    });
    try {
      await operate(client, parent, { action: "save", body });
    } catch (error) {
      return failure(error, "save");
    }
  };
  assert.match((await attempt(400))!, /did not accept something in this note/);
  for (const status of [401, 403, 404, 409, 429, 500])
    assert.match((await attempt(status))!, /Check your connection/);
  assert.match(failure(new TypeError("fetch failed"), "save"), /connection/);
});
