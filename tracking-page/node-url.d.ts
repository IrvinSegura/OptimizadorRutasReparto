// The one Node API vite.config.ts uses, so the apps need no @types/node just to resolve the @shared alias
declare module 'node:url' {
  export function fileURLToPath(url: string | URL): string
}
