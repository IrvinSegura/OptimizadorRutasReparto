// The PIN is never stored: only a slow salted hash, enough to unlock the app without signal. The server checks the
// PIN itself on every sign-in.

const ITERATIONS = 200_000

function toBase64(bytes: Uint8Array): string {
  return btoa(String.fromCharCode(...bytes))
}

function fromBase64(text: string): Uint8Array<ArrayBuffer> {
  return Uint8Array.from(atob(text), (c) => c.charCodeAt(0))
}

async function derive(pin: string, salt: Uint8Array<ArrayBuffer>): Promise<string> {
  const key = await crypto.subtle.importKey('raw', new TextEncoder().encode(pin), 'PBKDF2', false, ['deriveBits'])
  const bits = await crypto.subtle.deriveBits({ name: 'PBKDF2', hash: 'SHA-256', salt, iterations: ITERATIONS }, key, 256)
  return toBase64(new Uint8Array(bits))
}

export async function hashPin(pin: string): Promise<{ hash: string; salt: string }> {
  const salt = crypto.getRandomValues(new Uint8Array(16))
  return { hash: await derive(pin, salt), salt: toBase64(salt) }
}

export async function pinMatches(pin: string, hash: string, salt: string): Promise<boolean> {
  return (await derive(pin, fromBase64(salt))) === hash
}

/**
 * The same rule the server applies, so a weak PIN is caught before the network is needed.
 */
export function pinProblem(pin: string): string | null {
  if (!/^\d{4,8}$/.test(pin)) {
    return 'El PIN debe tener de 4 a 8 números'
  }
  if (/^(\d)\1+$/.test(pin)) {
    return 'No uses el mismo número repetido'
  }
  const digits = [...pin].map(Number)
  const step = digits[1] - digits[0]
  if (Math.abs(step) === 1 && digits.every((digit, i) => i === 0 || digit - digits[i - 1] === step)) {
    return 'No uses números seguidos como 1234'
  }
  return null
}
