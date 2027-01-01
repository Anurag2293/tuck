import type { JSONContent as Node } from "@tiptap/react";
import type {
  BlockObjectRequest,
  BlockObjectResponse,
  LanguageRequest,
  RichTextItemResponse,
} from "@notionhq/client/build/src/api-endpoints";
const lists: Record<string, string> = {
  bulletList: "bulleted_list_item",
  orderedList: "numbered_list_item",
  taskList: "to_do",
};
const types: Record<string, string> = {
  paragraph: "paragraph",
  heading_1: "heading",
  heading_2: "heading",
  heading_3: "heading",
  heading_4: "heading",
  quote: "blockquote",
  code: "codeBlock",
};
// Notion refuses the whole page when a code block names any other language
const languages: string[] = [
  "abap",
  "abc",
  "agda",
  "arduino",
  "ascii art",
  "assembly",
  "bash",
  "basic",
  "bnf",
  "c",
  "c#",
  "c++",
  "clojure",
  "coffeescript",
  "coq",
  "css",
  "dart",
  "dhall",
  "diff",
  "docker",
  "ebnf",
  "elixir",
  "elm",
  "erlang",
  "f#",
  "flow",
  "fortran",
  "gherkin",
  "glsl",
  "go",
  "graphql",
  "groovy",
  "haskell",
  "hcl",
  "html",
  "idris",
  "java",
  "javascript",
  "json",
  "julia",
  "kotlin",
  "latex",
  "less",
  "lisp",
  "livescript",
  "llvm ir",
  "lua",
  "makefile",
  "markdown",
  "markup",
  "matlab",
  "mathematica",
  "mermaid",
  "nix",
  "notion formula",
  "objective-c",
  "ocaml",
  "pascal",
  "perl",
  "php",
  "plain text",
  "powershell",
  "prolog",
  "protobuf",
  "purescript",
  "python",
  "r",
  "racket",
  "reason",
  "ruby",
  "rust",
  "sass",
  "scala",
  "scheme",
  "scss",
  "shell",
  "smalltalk",
  "solidity",
  "sql",
  "swift",
  "toml",
  "typescript",
  "vb.net",
  "verilog",
  "vhdl",
  "visual basic",
  "webassembly",
  "xml",
  "yaml",
  "java/c/c++/c#",
] satisfies LanguageRequest[];
const aliases: Record<string, LanguageRequest> = {
  asm: "assembly",
  cc: "c++",
  cpp: "c++",
  cxx: "c++",
  h: "c",
  hpp: "c++",
  cs: "c#",
  csharp: "c#",
  console: "shell",
  sh: "shell",
  zsh: "shell",
  dockerfile: "docker",
  ex: "elixir",
  exs: "elixir",
  erl: "erlang",
  fs: "f#",
  fsharp: "f#",
  golang: "go",
  gql: "graphql",
  hs: "haskell",
  htm: "html",
  cjs: "javascript",
  js: "javascript",
  jsx: "javascript",
  mjs: "javascript",
  jl: "julia",
  json5: "json",
  jsonc: "json",
  kt: "kotlin",
  kts: "kotlin",
  make: "makefile",
  md: "markdown",
  ml: "ocaml",
  objc: "objective-c",
  objectivec: "objective-c",
  pl: "perl",
  ps1: "powershell",
  pwsh: "powershell",
  proto: "protobuf",
  py: "python",
  python3: "python",
  rb: "ruby",
  rs: "rust",
  svg: "xml",
  terraform: "hcl",
  tf: "hcl",
  tex: "latex",
  ts: "typescript",
  tsx: "typescript",
  vb: "visual basic",
  vbnet: "vb.net",
  wasm: "webassembly",
  yml: "yaml",
};
function language(name?: string) {
  const key = (name ?? "").trim().toLowerCase();
  if (Object.hasOwn(aliases, key)) return aliases[key];
  return languages.includes(key) ? key : "plain text";
}
export function plain(node: Node): string {
  if (node.type === "hardBreak") return "\n";
  return (
    node.text ??
    node.content
      ?.map(plain)
      .join(
        ["paragraph", "heading", "codeBlock"].includes(node.type!) ? "" : "\n",
      ) ??
    ""
  );
}
export const titleOf = (doc: Node) =>
  Array.from(plain(doc).trim().split("\n")[0]).slice(0, 80).join("") ||
  "Untitled";
export function encode(nodes: Node[]): BlockObjectRequest[] {
  return nodes.flatMap((n): BlockObjectRequest[] => {
    if (Object.hasOwn(lists, n.type!))
      return (n.content ?? []).flatMap((item) => {
        if (item.content?.length !== 1 || item.content[0].type !== "paragraph")
          throw Error("unsupported");
        return encode([
          { ...item.content[0], type: lists[n.type!], attrs: item.attrs },
        ]);
      });
    if (n.type === "blockquote") {
      if (!n.content?.length || n.content.some((p) => p.type !== "paragraph"))
        throw Error("unsupported");
      return encode(n.content.map((p) => ({ ...p, type: "quote" })));
    }
    const kind =
      n.type === "heading"
        ? "heading_" + n.attrs?.level
        : n.type === "codeBlock"
          ? "code"
          : n.type!;
    if (!Object.hasOwn(types, kind) && !Object.values(lists).includes(kind))
      throw Error("unsupported");
    const rich_text = (n.content ?? []).flatMap((part) => {
      if (!["text", "hardBreak"].includes(part.type!))
        throw Error("unsupported");
      const annotations: Record<string, boolean> = {};
      let link: { url: string } | undefined;
      for (const m of part.marks ?? []) {
        if (m.type === "link" && /^(https?:\/\/|mailto:)/i.test(m.attrs?.href))
          link = { url: m.attrs?.href };
        else if (
          ["bold", "italic", "underline", "strike", "code"].includes(m.type)
        )
          annotations[m.type === "strike" ? "strikethrough" : m.type] = true;
        else throw Error("unsupported");
      }
      return (plain(part).match(/[\s\S]{1,950}/gu) ?? []).map((content) => ({
        type: "text",
        text: { content, link },
        annotations,
      }));
    });
    if (rich_text.length > 100) throw Error("unsupported");
    return [
      {
        type: kind,
        [kind]: {
          rich_text,
          ...(kind === "to_do"
            ? { checked: !!n.attrs?.checked }
            : kind === "code"
              ? { language: language(n.attrs?.language) }
              : {}),
        },
      } as unknown as BlockObjectRequest,
    ];
  });
}
export function decode(blocks: BlockObjectResponse[], title: string) {
  const content: Node[] = [];
  let locked = false;
  for (const b of blocks) {
    const k = b.type;
    const list = Object.keys(lists).find((key) => lists[key] === k);
    const data = b[k as keyof typeof b] as unknown as {
      rich_text?: RichTextItemResponse[];
      checked?: boolean;
      language?: string;
      caption?: unknown[];
      is_toggleable?: boolean;
    };
    if (
      b.has_children ||
      (!list && !Object.hasOwn(types, k)) ||
      data.caption?.length ||
      data.is_toggleable
    )
      locked = true;
    const spans: Node[] = [];
    for (const r of data.rich_text ?? []) {
      if (r.type !== "text") locked = true;
      const marks = [];
      for (const [key, on] of Object.entries(r.annotations))
        if (
          on &&
          ["bold", "italic", "underline", "strikethrough", "code"].includes(key)
        )
          marks.push({ type: key === "strikethrough" ? "strike" : key });
      if (r.href && /^(https?:\/\/|mailto:)/i.test(r.href))
        marks.push({ type: "link", attrs: { href: r.href } });
      if (r.plain_text) spans.push({ type: "text", text: r.plain_text, marks });
    }
    if (!data.rich_text)
      spans.push({ type: "text", text: "[" + k.replaceAll("_", " ") + "]" });
    const p = { type: "paragraph", content: spans };
    if (list) {
      if (content.at(-1)?.type !== list)
        content.push({ type: list, content: [] });
      content
        .at(-1)!
        .content!.push({
          type: list === "taskList" ? "taskItem" : "listItem",
          attrs: { checked: data.checked },
          content: [p],
        });
    } else if (k === "quote")
      content.push({ type: "blockquote", content: [p] });
    else
      content.push({
        ...p,
        type: types[k] || "paragraph",
        attrs: k.startsWith("heading")
          ? { level: Number(k.at(-1)) }
          : k === "code"
            ? { language: data.language }
            : undefined,
      });
  }
  const doc = { type: "doc", content };
  const split =
    !!title && title !== "Untitled" && title !== titleOf(doc).trim();
  if (split)
    content.unshift({
      type: "paragraph",
      content: [{ type: "text", text: title }],
    });
  return { doc, split, locked: locked || plain(doc).length > 60000 };
}
