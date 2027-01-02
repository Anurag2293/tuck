# Tuck for the web

Run `npm ci` and `npm run dev` from this folder with Node 22.23 or later. The app runs in guest mode without Clerk. Notes, drafts, pins, layout and appearance live in this browser, separately for each account and origin. Clearing site data removes local copies. Use a single editing tab. Guest notes stay in the guest profile when you sign in.

Use **Settings** at the bottom of the notes list to switch layouts and themes. The defaults are Notes alongside and Dark. On narrow screens, the notes button opens the list over the page. On macOS, press ⌘B to toggle the sidebar and ⌘⇧B for bold. Press Cmd/Ctrl + K to search, Cmd/Ctrl + Enter to save and Cmd/Ctrl + click to open a link.

## Connect Android and web

1. Use the same Clerk application and convex JWT template as the Android build. Set `VITE_CLERK_PUBLISHABLE_KEY` and `CLERK_SECRET_KEY` in web/.env.local for development and in the [Vercel preview environment](https://vercel.com/anurag2293s-projects/tuck-web/settings/environment-variables) for previews. Restart development or rebuild the preview after setting keys. Keep the secret key server-only.
2. Sign in through Settings. Use the Android app's Notion parent and a dedicated internal connection with read, insert and update permissions on that page. Enter them in Settings. The [Convex backend](../backend/README.md) encrypts the token and shares the connection with [Tuck for Android](../README.md) through your Clerk account. Disconnect removes that connection. Revoke the token in Notion if it should no longer be usable.
3. New notes now save to Notion. To send an existing local note, open its actions menu and choose **Save a copy to Notion**. The original remains local. Drafts stay local until saved. The list loads on sign-in and refreshes after saves. Use Refresh Notion to fetch changes from Android. Search matches remote titles and local text.

The web editor supports up to 60,000 characters and sends up to 100 top-level blocks per Notion save. Nested and unsupported Notion content is view-only, with placeholders for some blocks. Open the original page in Notion for the full content. Replaced blocks can lose comments and styling. Writes use multiple API calls. If a request fails, inspect the Notion page before trying again. When another edit is detected, save a copy or discard edits to reload. Restore remote pages in Notion and local notes in Trash within 30 days.

## Verification

- `npm run check` checks TypeScript.
- `npm test` runs simulated Notion operations without a live account.
- With the dev server running on port 5198, run `npx playwright install chromium` and `npm run test:browser`. Set URL for another origin or CHROMIUM for a local executable.
- `npm run build` generates the Vercel Build Output in .vercel/output using Nitro. For a preview with Clerk keys configured on Vercel, use a remote build so Vite receives the preview environment.

## Deployment

Merging to `main` deploys [usetuck.vercel.app](https://usetuck.vercel.app) through Vercel's GitHub integration. Other branches are not deployed. The Vercel project's root directory is `web`, so run `vercel deploy` from the repository root, not from this folder, for a manual preview, and add `--prod` for production. The Convex backend is not part of this and is still deployed by hand.
