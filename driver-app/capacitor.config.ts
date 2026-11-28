import type { CapacitorConfig } from '@capacitor/cli'

// The driver app installed on Android, from the same screens as the PWA (npm run android:sync builds and copies
// them). The phone serves them from https://localhost; the API address comes from .env.android
const config: CapacitorConfig = {
  appId: 'com.irvinsegura.routeplanner.driver',
  appName: 'Mi ruta',
  webDir: 'dist',
  android: {
    // Without it Android stops the GPS updates after about five minutes in the background
    useLegacyBridge: true,
  },
}

export default config
