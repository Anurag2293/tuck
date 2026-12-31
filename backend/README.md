# Tuck connection service

The web server and Tuck Account on Android both call POST /tuck using a short-lived Clerk JWT from the convex template. The template must have audience convex. Convex checks the issuer and audience in convex/auth.config.ts and derives the owner from the verified subject.

The connections table stores the Notion parent ID and an AES-GCM encrypted token per account. The encryption binds the token to the user and parent. The API returns the parent and connection status. It forwards supported requests to Notion and never returns the connection token. The integration's page permissions determine the full scope of access. Share only the Tuck parent page with a dedicated integration. The notes themselves are stored in Notion and on the client.

Run `npm ci` and `npm test` in this directory. The tests use a synthetic token and simulated Notion responses. For a fresh deployment, provision TUCK_KEY as 32 random bytes encoded in base64 through Convex environment variables. Never replace a key in use without migrating existing ciphertext. Use `npx convex dev --once` to deploy to the selected development environment. Update both clients' endpoints and the Clerk issuer when changing environments.
