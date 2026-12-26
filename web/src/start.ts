import { createStart, createCsrfMiddleware } from "@tanstack/react-start";
import { clerkMiddleware } from "@clerk/tanstack-react-start/server";
export const startInstance = createStart(() => ({
  requestMiddleware: [
    createCsrfMiddleware({ filter: (c) => c.handlerType === "serverFn" }),
    ...(import.meta.env.VITE_CLERK_PUBLISHABLE_KEY ? [clerkMiddleware()] : []),
  ],
}));
