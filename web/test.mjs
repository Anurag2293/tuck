import { chromium } from "playwright";
import assert from "node:assert/strict";
const b = await chromium.launch({ executablePath: process.env.CHROMIUM });
try {
  const p = await b.newPage({ viewport: { width: 1280, height: 800 } });
  p.setDefaultTimeout(5000);
  p.on("pageerror", console.error);
  p.on("console", (m) => {
    if (m.type() === "error") console.log(m.text().slice(0, 300));
  });
  await p.goto(process.env.URL || "http://localhost:5198");
  const note = p.getByRole("textbox", { name: "Note", exact: true });
  const button = (name) => p.getByRole("button", { name, exact: true }).click();
  await note.waitFor();
  assert.equal(await p.locator("html").getAttribute("data-theme"), "dark");
  await note.fill("Weekend in Kyoto");
  await p.keyboard.press("Meta+b");
  assert.equal(await p.locator("aside").isVisible(), false);
  await p.keyboard.press("Meta+b");
  assert.equal(await p.locator("aside").isVisible(), true);
  await p.keyboard.press("End");
  await p.keyboard.type("!");
  assert.equal(await note.locator("strong").count(), 0);
  await p.keyboard.press("Backspace");
  await p.keyboard.press("Meta+Shift+b");
  await p.keyboard.type("!");
  assert.equal(await note.locator("strong").count(), 1);
  assert.equal(await note.locator("blockquote").count(), 0);
  await p.keyboard.press("Meta+Shift+b");
  await p.keyboard.press("Backspace");
  await p.keyboard.press("Home");
  await button("Format");
  for (const level of [3, 4]) {
    await button("Heading " + level);
    await note.locator("h" + level).waitFor();
  }
  await button("Heading 1");
  await p.keyboard.press("End");
  await p.keyboard.press("Enter");
  await p.keyboard.type("Take the early train on Saturday.");
  await p.keyboard.press("Enter");
  await button("Checklist");
  await p.keyboard.type("Pack the camera");
  await p.reload();
  await note.waitFor();
  assert.match(await note.innerText(), /Pack the camera/);
  await button("Tuck");
  await p.getByText("Weekend in Kyoto", { exact: true }).first().click();
  await note.locator("h1").waitFor();
  await note.getByRole("checkbox").check();
  await p.screenshot({ path: "/tmp/tuck-web.png" });
  await button("Save");
  await button("Settings");
  await button("Writing first");
  await button("Close settings");
  await p.reload();
  await note.waitFor();
  assert.equal(await p.locator("aside").isVisible(), false);
  await p.setViewportSize({ width: 390, height: 790 });
  await button("Notes");
  await p.getByPlaceholder("Search notes").fill("camera");
  await p.getByText("Weekend in Kyoto", { exact: true }).first().click();
  await note.locator("h1").waitFor();
  assert(await note.getByRole("checkbox").isChecked());
  await p.screenshot({ path: "/tmp/tuck-mobile.png" });
  p.on("dialog", (d) => d.accept());
  await button("Note actions");
  await button("Move to trash");
  await button("Notes");
  await button("Trash");
  await p.getByText("Weekend in Kyoto", { exact: true }).first().click();
  await button("Note actions");
  await button("Restore");
  // Typing right after a duplicate and a pin keeps both
  await p.setViewportSize({ width: 1280, height: 800 });
  await button("Notes");
  await p.getByText("Weekend in Kyoto", { exact: true }).first().click();
  await note.locator("h1").waitFor();
  await button("Note actions");
  await button("Duplicate");
  await button("Pin");
  await note.click();
  await p.keyboard.press("Meta+u");
  await p.keyboard.type("later");
  await note.locator("u").getByText("later").waitFor();
  const saved = await p.evaluate(() =>
    JSON.parse(localStorage.getItem("tuck.v1.guest")),
  );
  assert.equal(saved.notes.length, 2);
  assert.equal(saved.pins.length, 1);
  assert.equal(Object.keys(saved.drafts).length, 1);
  console.log("Passed");
} finally {
  await b.close();
}
