import { createFileRoute } from "@tanstack/react-router";
import { SignInButton, UserButton, useAuth } from "@clerk/tanstack-react-start";
import { useState, useEffect, useRef, lazy, Suspense } from "react";
import {
  Settings,
  Search,
  SquarePen,
  Trash2,
  RefreshCw,
  Pin,
  X,
  ChevronLeft,
  PanelLeft,
  Square,
  Check,
  ArrowDownAZ,
  Clock3,
  NotebookPen,
} from "lucide-react";
import { sync, type RequestData } from "../api";
import type { Page } from "../Editor";
import { titleOf, plain } from "../blocks";
const Writer = lazy(() =>
  import("../Editor").then((m) => ({ default: m.Writer })),
);
const clerk = !!import.meta.env.VITE_CLERK_PUBLISHABLE_KEY;
export const Route = createFileRoute("/")({
  ssr: false,
  component: () => (clerk ? <Account /> : <App />),
});
function Account() {
  const { isLoaded, userId } = useAuth();
  return isLoaded ? <App key={userId} user={userId ?? undefined} /> : null;
}
type Summary = { title: string; id: string; updated: number };
type Local = Summary & { body: Page["body"]; deleted?: number };
type Library = {
  notes: Local[];
  pins: string[];
  drafts: Record<string, Page>;
  layout?: string;
  theme?: string;
  alpha?: boolean;
};
type Question = { title: string; text: string; action: string };
function Confirm({
  title,
  text,
  action,
  answer,
}: Question & { answer: (yes: boolean) => void }) {
  const dialog = useRef<HTMLDialogElement>(null);
  useEffect(() => dialog.current?.showModal(), []);
  return (
    <dialog
      ref={dialog}
      className="max-w-95"
      role="alertdialog"
      aria-labelledby="confirm-title"
      aria-describedby="confirm-text"
      onClose={(ev) => answer(ev.currentTarget.returnValue === "yes")}
    >
      <h2 id="confirm-title" className="font-bold text-xl">
        {title}
      </h2>
      <p id="confirm-text" className="hint mt-2">
        {text}
      </p>
      <form method="dialog" className="flex justify-end gap-2 mt-6">
        <button className="cancel">Cancel</button>
        <button className="primary" value="yes">
          {action}
        </button>
      </form>
    </dialog>
  );
}
const blank = (): Page => ({
  id: "",
  body: { type: "doc", content: [{ type: "paragraph" }] },
});
function App({ user }: { user?: string }) {
  const key = "tuck.v1." + (user || "guest");
  const snapshot = useRef<string | null>(null);
  const [db, setDb] = useState<Library>(() => {
    snapshot.current = localStorage.getItem(key);
    const data: Library = JSON.parse(snapshot.current || "null") ?? {
      notes: [],
      pins: [],
      drafts: {},
    };
    data.notes = data.notes.filter(
      (n) => !n.deleted || Date.now() - n.deleted < 30 * 86400000,
    );
    return data;
  });
  const [page, setPage] = useState<Page>(db.drafts[""] || blank());
  const [remote, setRemote] = useState<Summary[]>([]);
  const [parent, setParent] = useState("");
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState("");
  const [msg, setMsg] = useState("");
  const [trash, setTrash] = useState(false);
  const [q, setQ] = useState("");
  const [settings, setSettings] = useState(false);
  const [toggle, setToggle] = useState(false);
  const [question, setQuestion] = useState<
    Question & { answer: (yes: boolean) => void }
  >();
  const [failed, setFailed] = useState(false);
  const [generation, bump] = useState(0);
  const dialog = useRef<HTMLDialogElement>(null);
  const focus = db.layout === "focus";
  const active = db.notes.find((n) => n.id === page.id);
  const pinned = db.pins.includes(page.id);
  const cloud = !!parent;
  const dirty = !!db.drafts[page.id];
  function persist(patch: Partial<Library>) {
    const next = { ...db, ...patch };
    try {
      if (localStorage.getItem(key) !== snapshot.current) {
        setError(
          "Notes changed in another tab. Copy any edits and reload before continuing.",
        );
        return false;
      }
      const value = JSON.stringify(next);
      localStorage.setItem(key, value);
      snapshot.current = value;
      setFailed(false);
    } catch {
      setFailed(true);
      return false;
    }
    setDb(next);
    return true;
  }
  function ask(question: Question) {
    return new Promise<boolean>((resolve) =>
      setQuestion({
        ...question,
        answer: (yes) => {
          setQuestion(undefined);
          resolve(yes);
        },
      }),
    );
  }
  function draftsWithout(id: string) {
    const drafts = { ...db.drafts };
    delete drafts[id];
    return drafts;
  }
  function select(next: Page) {
    setPage(next);
    bump((x) => x + 1);
    setToggle(false);
    setError("");
  }
  async function request(data: RequestData) {
    setLoading(true);
    setError("");
    try {
      const result = await sync({ data });
      if ("error" in result && result.error) {
        setError(result.error);
        return;
      }
      if ("connected" in result) {
        setRemote("notes" in result && result.notes ? result.notes : []);
        setParent("parent" in result && result.parent ? result.parent : "");
      }
      return result;
    } catch {
      setError("Could not reach Tuck. Check your network and sign in again.");
    } finally {
      setLoading(false);
    }
  }
  useEffect(() => {
    if (user) void request({ action: "list" });
  }, [user]);
  useEffect(() => {
    if (msg) {
      const timer = setTimeout(() => setMsg(""), 2600);
      return () => clearTimeout(timer);
    }
  }, [msg]);
  useEffect(() => {
    document.documentElement.dataset.theme = db.theme || "dark";
  }, [db.theme]);
  useEffect(() => {
    if (settings) dialog.current?.showModal();
    else dialog.current?.close();
  }, [settings]);
  useEffect(() => {
    function keydown(ev: KeyboardEvent) {
      if (document.querySelector("dialog[open]")) return;
      if (ev.key === "Escape") setToggle(false);
      if (
        ev.metaKey &&
        !ev.altKey &&
        !ev.ctrlKey &&
        !ev.shiftKey &&
        ev.key.toLowerCase() === "b" &&
        !ev.isComposing
      ) {
        ev.preventDefault();
        ev.stopPropagation();
        if (!ev.repeat) setToggle((open) => !open);
        return;
      }
      if ((ev.ctrlKey || ev.metaKey) && ev.key === "k") {
        ev.preventDefault();
        setToggle(focus || innerWidth <= 740);
        requestAnimationFrame(() =>
          document.querySelector<HTMLInputElement>("#search")?.focus(),
        );
      }
    }
    window.addEventListener("keydown", keydown, true);
    return () => window.removeEventListener("keydown", keydown, true);
  });
  async function resetEdits() {
    if (
      !(await ask({
        title: "Discard unsaved edits?",
        text: "The saved version will reopen. This can’t be undone.",
        action: "Discard",
      }))
    )
      return;
    const n = notes.find((n) => n.id === page.id);
    if (n && persist({ drafts: draftsWithout(page.id) })) void open(n, true);
  }
  function draft() {
    select(db.drafts[""] || blank());
    setTrash(false);
    setQ("");
  }
  async function open(n: Summary, refresh = false) {
    if (!refresh && db.drafts[n.id]) return select(db.drafts[n.id]);
    if ("body" in n) return select({ id: n.id, body: n.body as Page["body"] });
    const res = await request({ action: "open", id: n.id });
    if (res && "body" in res && res.body)
      select({
        id: n.id,
        body: JSON.parse(res.body),
        revision: res.revision,
        locked: res.locked,
      });
  }
  async function save(body: Page["body"], copy: boolean) {
    const toNotion = !!page.revision || (cloud && (!page.id || copy));
    if (toNotion) {
      const result = await request({
        action: "save",
        id: copy ? undefined : page.id || undefined,
        revision: copy ? undefined : page.revision,
        body: JSON.stringify(body),
      });
      if (!result || !("saved" in result)) return;
      if (
        (!copy || page.revision) &&
        !persist({ drafts: draftsWithout(page.id) })
      )
        return;
      if (!copy || page.revision)
        select(page.id ? db.drafts[""] || blank() : blank());
      setMsg("Saved to Notion");
      await request({ action: "list" });
    } else {
      const id = copy || !page.id ? crypto.randomUUID() : page.id;
      const note = { id, title: titleOf(body), body, updated: Date.now() };
      if (
        !persist({
          notes: [note, ...db.notes.filter((n) => n.id !== id)],
          drafts: copy ? db.drafts : draftsWithout(page.id),
        })
      )
        return;
      if (!copy) select(page.id ? db.drafts[""] || blank() : blank());
      setMsg(copy ? "Duplicated" : "Tucked on this device");
    }
    setTrash(false);
    setQ("");
  }
  async function remove() {
    if (
      !active?.deleted &&
      !(await ask(
        page.id
          ? {
              title: `Move this ${page.revision ? "page" : "note"} to trash?`,
              text:
                (page.revision
                  ? "It moves to Notion’s trash on all your devices. You can restore it in Notion."
                  : "You can restore it from Trash for 30 days.") +
                (dirty ? " Your unsaved edits will be lost." : ""),
              action: "Move to trash",
            }
          : {
              title: "Discard this draft?",
              text: "This can’t be undone.",
              action: "Discard",
            },
      ))
    )
      return;
    if (page.revision) {
      const result = await request({
        action: "trash",
        id: page.id,
        revision: page.revision,
      });
      if (!result || !("saved" in result)) return;
      setRemote(remote.filter((n) => n.id !== page.id));
    }
    if (
      persist({
        notes: db.notes.map((n) =>
          n.id === page.id
            ? { ...n, deleted: n.deleted ? undefined : Date.now() }
            : n,
        ),
        drafts: draftsWithout(page.id),
      })
    ) {
      select(page.id ? db.drafts[""] || blank() : blank());
      setTrash(false);
    }
  }
  const notes: Summary[] = [
    ...db.notes.filter((n) => !!n.deleted === trash),
    ...(trash ? [] : remote),
  ];
  const filtered = notes
    .filter((n) =>
      (n.title + ("body" in n ? " " + plain((n as Local).body) : ""))
        .toLowerCase()
        .includes(q.trim().toLowerCase()),
    )
    .sort(
      (a, b) =>
        Number(db.pins.includes(b.id)) - Number(db.pins.includes(a.id)) ||
        (db.alpha ? a.title.localeCompare(b.title) : b.updated - a.updated),
    );
  const layout = focus ? "focus" : "side";
  return (
    <main className={layout + (toggle ? " toggle" : "")}>
      <div className="shade" onClick={() => setToggle(false)} />
      <aside className="flex flex-col">
        <div className="flex items-center justify-between h-18 shrink-0 px-5">
          <div className="flex items-center gap-2 text-[23px] font-bold tracking-tight">
            <img className="brand" src="/tuck.svg" width="23" alt="" />
            Tuck
          </div>
          <button title="New note" disabled={loading} onClick={draft}>
            <SquarePen />
          </button>
        </div>
        <label className="search flex items-center gap-2 mx-5 px-3">
          <Search size={17} />
          <input
            id="search"
            className="min-w-0 grow"
            placeholder="Search notes"
            value={q}
            onChange={(ev) => setQ(ev.target.value)}
          />
          {q ? (
            <button title="Clear" onClick={() => setQ("")}>
              <X />
            </button>
          ) : (
            <kbd>⌘ K</kbd>
          )}
        </label>
        <div className="flex items-center justify-between pl-6 pr-4 mt-5 mb-1">
          <h2 className="font-semibold flex items-center">
            {trash && (
              <button title="Back" onClick={() => setTrash(false)}>
                <ChevronLeft />
              </button>
            )}
            {trash ? "Trash" : "Notes"}{" "}
            <span className="text-muted ml-2 text-sm font-normal">
              {filtered.length}
            </span>
          </h2>
          <div className="flex text-muted">
            {user && (
              <button
                disabled={loading}
                title="Refresh Notion"
                onClick={() => request({ action: "list" })}
              >
                <RefreshCw className={loading ? "animate-spin" : ""} />
              </button>
            )}
            <button
              title={db.alpha ? "Sort by recent" : "Sort by title"}
              onClick={() => persist({ alpha: !db.alpha })}
            >
              {db.alpha ? <ArrowDownAZ /> : <Clock3 />}
            </button>
          </div>
        </div>
        <div className="overflow-auto grow px-3">
          {trash && (
            <p className="hint px-3">
              Local notes stay here for 30 days. Restore synced pages in Notion.
            </p>
          )}
          {!trash && db.drafts[""] && (
            <button className="row" onClick={draft}>
              <span className="text-accent">Draft</span>
              <span className="truncate">{titleOf(db.drafts[""].body)}</span>
            </button>
          )}
          {filtered.map((n) => (
            <button
              key={n.id}
              disabled={loading}
              className={"row " + (page.id === n.id ? "selected" : "")}
              onClick={() => open(n)}
            >
              <span className="flex items-center gap-2">
                {db.pins.includes(n.id) && <Pin size={14} />}
                <b className="truncate font-semibold">
                  {n.title || "Untitled"}
                </b>
              </span>
              <span className="hint flex gap-2">
                {new Date(n.updated).toLocaleDateString(undefined, {
                  month: "short",
                  day: "numeric",
                })}
                <span className="truncate">
                  {db.drafts[n.id]
                    ? "Unsaved edits"
                    : "body" in n
                      ? plain((n as Local).body)
                          .trim()
                          .split("\n")
                          .slice(1)
                          .join(" ") || "On this device"
                      : "Notion"}
                </span>
              </span>
            </button>
          ))}
          {!filtered.length && !loading && (
            <div className="text-center text-muted px-5 text-sm mt-12">
              <NotebookPen className="mx-auto mb-3" strokeWidth={1.4} />
              {q
                ? "No matching notes"
                : trash
                  ? "Trash is empty"
                  : "Tucked notes will appear here."}
            </div>
          )}
        </div>
        <div className="flex mx-4 py-3 border-t border-line gap-1 items-center">
          {user && (
            <div className="account grow min-w-0">
              <UserButton
                showName
                appearance={{
                  elements: {
                    userButtonBox: "profileBox",
                    userButtonOuterIdentifier: "profileName",
                    avatarBox: "profilePhoto",
                    userButtonTrigger: "profileTrigger",
                  },
                }}
              />
            </div>
          )}
          <button
            className={user ? "" : "mr-auto"}
            aria-label="Settings"
            title="Settings"
            onClick={() => {
              setError("");
              setSettings(true);
            }}
          >
            <Settings />
            {!user && "Settings"}
          </button>
          <button
            title="Trash"
            onClick={() => {
              setTrash(!trash);
              setQ("");
            }}
          >
            <Trash2 />
          </button>
        </div>
      </aside>
      <section className="flex flex-col grow min-w-0">
        {failed && (
          <p role="alert">
            Browser storage full. Copy your edits before leaving.
          </p>
        )}
        {error && !settings && (
          <p role="alert" onClick={() => setError("")}>
            {error}
          </p>
        )}
        {msg && <div role="status">{msg}</div>}
        <Suspense>
          <Writer
            key={generation}
            page={page}
            dirty={dirty}
            busy={loading}
            pinned={pinned}
            cloud={cloud}
            deleted={!!active?.deleted}
            showNotes={() => setToggle(!toggle)}
            change={(body) =>
              persist({
                drafts: { ...db.drafts, [page.id]: { ...page, body } },
              })
            }
            save={save}
            resetEdits={resetEdits}
            remove={remove}
            pin={() =>
              persist({
                pins: pinned
                  ? db.pins.filter((id) => id !== page.id)
                  : [page.id, ...db.pins],
              })
            }
            notify={setMsg}
          />
        </Suspense>
      </section>
      {settings && (
        <dialog ref={dialog} onClose={() => setSettings(false)}>
          <div className="flex items-center justify-between mb-5">
            <h2 className="font-bold text-xl">Settings</h2>
            <button title="Close settings" onClick={() => setSettings(false)}>
              <X />
            </button>
          </div>
          <h3>Layout</h3>
          <div className="flex gap-2">
            {["side", "focus"].map((v, i) => (
              <button
                className="option"
                key={v}
                aria-pressed={layout === v}
                onClick={() => {
                  if (persist({ layout: v })) setToggle(false);
                }}
              >
                {i ? <Square /> : <PanelLeft />}
                {i ? "Writing first" : "Notes alongside"}
              </button>
            ))}
          </div>
          <h3>Appearance</h3>
          <div className="flex gap-2">
            {["system", "light", "dark"].map((theme) => (
              <button
                className="option capitalize"
                key={theme}
                aria-pressed={(db.theme || "dark") === theme}
                onClick={() => persist({ theme })}
              >
                {theme}
              </button>
            ))}
          </div>
          <h3>Notion</h3>
          {error && <p role="alert">{error}</p>}
          {!user ? (
            <>
              <p className="hint mb-3">
                Notes and drafts stay in this browser.{" "}
                {clerk
                  ? "Sign in to connect your Android notebook. Guest notes remain in the guest profile."
                  : "Clerk keys are required to enable sign-in and Notion sync."}
              </p>
              {clerk && (
                <SignInButton mode="modal">
                  <button
                    className="primary"
                    onClick={() => setSettings(false)}
                  >
                    Sign in
                  </button>
                </SignInButton>
              )}
            </>
          ) : cloud ? (
            <>
              <p className="hint mb-3">
                Connected to{" "}
                <a
                  className="underline"
                  href={"https://www.notion.so/" + parent}
                  target="_blank"
                  rel="noreferrer"
                >
                  your Notion page
                </a>
                . New notes go to Notion. Drafts and existing local notes stay
                on this device.
              </p>
              <button
                disabled={loading}
                onClick={async () => {
                  if (
                    await ask({
                      title: "Disconnect Notion?",
                      text: "Saved pages will remain in Notion.",
                      action: "Disconnect",
                    })
                  ) {
                    const r = await request({ action: "disconnect" });
                    if (r && "connected" in r && page.revision) draft();
                  }
                }}
              >
                Disconnect
              </button>
            </>
          ) : (
            <form
              className="grid gap-3"
              onSubmit={async (ev) => {
                ev.preventDefault();
                const form = new FormData(ev.currentTarget);
                const result = await request({
                  action: "connect",
                  parent: String(form.get("parent")),
                  token: String(form.get("token")),
                });
                if (result && "connected" in result && result.connected) {
                  setSettings(false);
                  setMsg("Connected to Notion");
                }
              }}
            >
              <p className="hint">
                Share the same parent page used on Android with a dedicated
                Notion integration. Convex encrypts the token for your Clerk
                account. Android and web use the same connection.
              </p>
              <input
                required
                name="parent"
                placeholder="Parent page URL or ID"
              />
              <input
                required
                name="token"
                type="password"
                autoComplete="off"
                placeholder="Notion connection token"
                minLength={10}
              />
              <button className="primary" disabled={loading}>
                <Check />
                Connect
              </button>
            </form>
          )}
        </dialog>
      )}
      {question && <Confirm {...question} />}
    </main>
  );
}
