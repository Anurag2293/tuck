import {
  useEditor,
  EditorContent,
  useEditorState,
  type Editor,
  type JSONContent,
} from "@tiptap/react";
import { StarterKit } from "@tiptap/starter-kit";
import { TaskItem } from "@tiptap/extension-task-item";
import { TaskList } from "@tiptap/extension-task-list";
import { CharacterCount } from "@tiptap/extension-character-count";
import { Placeholder } from "@tiptap/extension-placeholder";
import { Markdown } from "@tiptap/markdown";
import {
  ArrowUp,
  Bold,
  Italic,
  Strikethrough,
  Heading1,
  Heading2,
  Heading3,
  Heading4,
  List,
  ListOrdered,
  ListChecks,
  Quote,
  Code,
  SquareCode,
  Link,
  Undo2,
  Redo2,
  Copy,
  Pin,
  Trash2,
  Files,
  Ellipsis,
  ExternalLink,
  PanelLeft,
  Check,
  RotateCcw,
  CloudUpload,
} from "lucide-react";
import { useEffect, useRef, useState } from "react";
import { plain } from "./blocks";
export type Page = {
  id: string;
  body: JSONContent;
  revision?: string;
  locked?: boolean;
};
type Props = {
  page: Page;
  busy: boolean;
  pinned: boolean;
  cloud: boolean;
  dirty: boolean;
  deleted: boolean;
  showNotes: () => void;
  change: (doc: JSONContent) => void;
  save: (doc: JSONContent, copy: boolean) => void;
  resetEdits: () => void;
  remove: () => void;
  pin: () => void;
  notify: (s: string) => void;
};
function LinkDialog({ e, close }: { e: Editor; close: () => void }) {
  const dialog = useRef<HTMLDialogElement>(null);
  const input = useRef<HTMLInputElement>(null);
  const [href] = useState<string>(e.getAttributes("link").href || "");
  const [invalid, setInvalid] = useState(false);
  useEffect(() => {
    dialog.current?.showModal();
    input.current?.select();
  }, []);
  function apply(url: string) {
    const c = e.chain().focus().extendMarkRange("link");
    if (url) c.setLink({ href: url }).run();
    else c.unsetLink().run();
  }
  return (
    <dialog
      ref={dialog}
      className="max-w-95"
      aria-labelledby="link-title"
      onClose={() => {
        // The browser gives the editor focus back, but not its selection
        e.view.focus();
        close();
      }}
    >
      <h2 id="link-title" className="font-bold text-xl">
        {href ? "Edit link" : "Add link"}
      </h2>
      <form
        method="dialog"
        className="grid gap-3 mt-4"
        onSubmit={(ev) => {
          const url = input.current!.value.trim();
          if (url && !/^(https?:\/\/\S+|mailto:\S+)$/i.test(url)) {
            ev.preventDefault();
            setInvalid(true);
            input.current!.focus();
          } else apply(url);
        }}
      >
        <input
          ref={input}
          aria-label="Link URL"
          aria-invalid={invalid}
          aria-describedby={invalid ? "link-error" : undefined}
          inputMode="url"
          autoComplete="off"
          autoCapitalize="none"
          spellCheck={false}
          defaultValue={href || "https://"}
          onChange={() => setInvalid(false)}
        />
        {invalid && (
          <p id="link-error" role="alert">
            Use an https://, http:// or mailto: link.
          </p>
        )}
        <div className="flex justify-end gap-2 mt-3">
          {href && (
            <button
              type="button"
              className="cancel text-accent mr-auto"
              onClick={() => {
                apply("");
                dialog.current?.close();
              }}
            >
              Remove
            </button>
          )}
          <button
            type="button"
            className="cancel"
            onClick={() => dialog.current?.close()}
          >
            Cancel
          </button>
          <button className="primary">{href ? "Save link" : "Add link"}</button>
        </div>
      </form>
    </dialog>
  );
}
function Format({ e }: { e: Editor }) {
  const [link, setLink] = useState(false);
  useEditorState({
    editor: e,
    selector: ({ transactionNumber }) => transactionNumber,
  });
  const chain = () => e.chain().focus();
  const options = [
    ["Bold", Bold, "bold", () => chain().toggleBold().run()],
    ["Italic", Italic, "italic", () => chain().toggleItalic().run()],
    [
      "Strikethrough",
      Strikethrough,
      "strike",
      () => chain().toggleStrike().run(),
    ],
    [
      "Heading 1",
      Heading1,
      "heading",
      () => chain().toggleHeading({ level: 1 }).run(),
      { level: 1 },
    ],
    [
      "Heading 2",
      Heading2,
      "heading",
      () => chain().toggleHeading({ level: 2 }).run(),
      { level: 2 },
    ],
    [
      "Heading 3",
      Heading3,
      "heading",
      () => chain().toggleHeading({ level: 3 }).run(),
      { level: 3 },
    ],
    [
      "Heading 4",
      Heading4,
      "heading",
      () => chain().toggleHeading({ level: 4 }).run(),
      { level: 4 },
    ],
    ["Checklist", ListChecks, "taskList", () => chain().toggleTaskList().run()],
    ["Bullets", List, "bulletList", () => chain().toggleBulletList().run()],
    [
      "Numbers",
      ListOrdered,
      "orderedList",
      () => chain().toggleOrderedList().run(),
    ],
    ["Quote", Quote, "blockquote", () => chain().toggleBlockquote().run()],
    ["Inline code", Code, "code", () => chain().toggleCode().run()],
    [
      "Code block",
      SquareCode,
      "codeBlock",
      () => chain().toggleCodeBlock().run(),
    ],
    ["Link", Link, "link", () => setLink(true)],
  ] as const;
  return (
    <div className="format flex flex-wrap">
      {options.map(([name, Icon, type, act, attrs]) => (
        <button
          key={name}
          title={name}
          aria-label={name}
          aria-pressed={e.isActive(type, attrs)}
          onMouseDown={(ev) => ev.preventDefault()}
          onClick={act}
        >
          <Icon />
        </button>
      ))}
      {link && <LinkDialog e={e} close={() => setLink(false)} />}
    </div>
  );
}
export function Writer({
  page,
  busy,
  pinned,
  cloud,
  dirty,
  deleted,
  showNotes,
  change,
  save,
  resetEdits,
  remove,
  pin,
  notify,
}: Props) {
  const [format, setFormat] = useState(false);
  const [menu, setMenu] = useState(false);
  const readonly = deleted || page.locked;
  const e = useEditor({
    immediatelyRender: false,
    extensions: [
      StarterKit.configure({
        heading: { levels: [1, 2, 3, 4] },
        link: { openOnClick: false, defaultProtocol: "https" },
        trailingNode: false,
      }),
      TaskList,
      TaskItem,
      CharacterCount.configure({ limit: 60000 }),
      Placeholder.configure({
        placeholder: "Start writing…",
        showOnlyCurrent: false,
        includeChildren: false,
      }),
      Markdown,
    ],
    content: page.body,
    editable: !readonly,
    autofocus: !readonly && window.innerWidth > 740 ? "end" : false,
    editorProps: {
      attributes: {
        "aria-label": "Note",
        role: "textbox",
        "aria-multiline": "true",
      },
      handleClick: (_, __, event) => {
        const a = (event.target as HTMLElement).closest("a");
        if (
          a &&
          (event.metaKey || event.ctrlKey || readonly) &&
          /^(https?:|mailto:)/i.test(a.href)
        ) {
          window.open(a.href, "_blank", "noopener,noreferrer");
          return true;
        }
        return false;
      },
    },
    onUpdate: ({ editor }) => change(editor.getJSON()),
  });
  useEffect(() => {
    e?.setEditable(!readonly && !busy, false);
  }, [readonly, busy, e]);
  const stats = useEditorState({
    editor: e,
    selector: ({ editor }) =>
      editor
        ? {
            undo: editor.can().undo(),
            redo: editor.can().redo(),
            words: editor.storage.characterCount.words(),
            chars: editor.storage.characterCount.characters(),
            empty: !plain(editor.getJSON()).trim(),
          }
        : null,
  }) ?? {
    undo: false,
    redo: false,
    words: e?.storage.characterCount.words(),
    chars: e?.storage.characterCount.characters(),
    empty: !e || e.isEmpty,
  };
  useEffect(() => {
    function key(ev: KeyboardEvent) {
      if (document.querySelector("dialog[open]")) return;
      if (
        ev.metaKey &&
        ev.shiftKey &&
        !ev.altKey &&
        ev.key.toLowerCase() === "b" &&
        e?.isFocused &&
        e.isEditable
      ) {
        ev.preventDefault();
        ev.stopPropagation();
        if (!ev.repeat) e.commands.toggleBold();
        return;
      }
      if (ev.key === "Escape") {
        setMenu(false);
        setFormat(false);
      }
      if (
        (ev.metaKey || ev.ctrlKey) &&
        ev.key === "Enter" &&
        e &&
        !readonly &&
        !stats?.empty &&
        !busy
      ) {
        ev.preventDefault();
        save(e.getJSON(), false);
      }
    }
    window.addEventListener("keydown", key, true);
    return () => window.removeEventListener("keydown", key, true);
  });
  if (!e) return null;
  async function copy(value: string) {
    try {
      await navigator.clipboard.writeText(value);
      notify("Copied");
    } catch {
      notify("Clipboard access denied");
    }
  }
  return (
    <>
      <header className="flex items-center gap-3 px-4 sm:px-7 h-18 shrink-0">
        <button title="Notes" aria-keyshortcuts="Meta+B" onClick={showNotes}>
          <PanelLeft />
        </button>
        <span className="text-sm text-muted flex items-center gap-2">
          {busy
            ? "Working…"
            : deleted
              ? "Trash"
              : readonly
                ? "View only"
                : dirty
                  ? "Draft on this device"
                  : page.revision
                    ? "Notion"
                    : page.id
                      ? "On this device"
                      : "New note"}
          {dirty && <Check size={15} />}
        </span>
        <div className="grow" />
        {page.revision && (
          <a
            title="Open in Notion"
            href={"https://www.notion.so/" + page.id.replaceAll("-", "")}
            target="_blank"
            rel="noreferrer"
          >
            <ExternalLink size={18} />
          </a>
        )}
        {page.id && !deleted && (
          <button
            title={pinned ? "Unpin" : "Pin"}
            aria-pressed={pinned}
            onClick={pin}
          >
            <Pin />
          </button>
        )}
        <button title="Note actions" onClick={() => setMenu(!menu)}>
          <Ellipsis />
        </button>
        {menu && (
          <>
            <div
              className="fixed inset-0 z-20"
              onClick={() => setMenu(false)}
            />
            <div
              className="menu fixed right-5 top-15 z-30"
              onClick={() => setMenu(false)}
            >
              <p className="text-muted text-sm px-3 py-2">
                {stats.words} words · {stats.chars} / 60,000
              </p>
              <button onClick={() => copy(e.getText())}>
                <Copy />
                Copy text
              </button>
              <button onClick={() => copy(e.getMarkdown())}>
                <Files />
                Copy as Markdown
              </button>
              {!readonly && (
                <button
                  disabled={busy || stats.empty}
                  onClick={() => save(e.getJSON(), true)}
                >
                  {cloud ? <CloudUpload /> : <Files />}
                  {cloud ? "Save a copy to Notion" : "Duplicate"}
                </button>
              )}
              {dirty && page.id && (
                <button disabled={busy} onClick={resetEdits}>
                  <RotateCcw />
                  Discard edits
                </button>
              )}
              {!page.locked && (
                <button
                  disabled={busy}
                  className="text-accent"
                  onClick={remove}
                >
                  {deleted ? <RotateCcw /> : <Trash2 />}
                  {deleted
                    ? "Restore"
                    : page.id
                      ? "Move to trash"
                      : "Discard draft"}
                </button>
              )}
            </div>
          </>
        )}
      </header>
      <div
        className="grow overflow-auto min-h-0"
        onClick={(ev) => {
          if (ev.target === ev.currentTarget) e.commands.focus("end");
        }}
      >
        <EditorContent editor={e} className="sheet pt-[7vh] pb-12" />
      </div>
      {!readonly && (
        <footer className="sheet shrink-0">
          {format && <Format e={e} />}
          <div className="flex items-center gap-1 border-t border-line py-4">
            <button
              className="text-xl font-medium"
              title="Format"
              aria-label="Format"
              aria-pressed={format}
              onMouseDown={(ev) => ev.preventDefault()}
              onClick={() => setFormat(!format)}
            >
              Aa
            </button>
            <span className="h-5 w-px bg-line mx-2" />
            <button
              title="Undo"
              disabled={!stats.undo}
              onClick={() => e.chain().focus().undo().run()}
            >
              <Undo2 />
            </button>
            <button
              title="Redo"
              disabled={!stats.redo}
              onClick={() => e.chain().focus().redo().run()}
            >
              <Redo2 />
            </button>
            <div className="grow" />
            <button
              className="primary"
              disabled={busy || stats.empty}
              title="Save (⌘/Ctrl + Enter)"
              onClick={() => save(e.getJSON(), false)}
            >
              {page.id ? "Save" : "Tuck"}
              <ArrowUp />
            </button>
          </div>
        </footer>
      )}
    </>
  );
}
