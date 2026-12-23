# VYBE Website
The official website for VYBE Android music player. Built with the original GPL-3.0 SvelteKit website layout from [Plezy](https://github.com/edde746/plezy/tree/b3d4e66da12e340c8653c777f85aef5bb777ad97/website), adapted for VYBE on 23 December 2026.

The original layout and animations are by Plezy contributors; the VYBE screenshots, logo, metadata, copy, release resolver, app links, and support pages are VYBE-specific. No Plezy trademark assets, user reviews or services are used. See the repository's GPL-3.0 LICENSE for the license text. VYBE and Plezy are independent projects.

## Development
```
npm ci
npm run check
npm run build
npm run preview
```
Deploy with Vercel Root Directory `Website`; the static SvelteKit output is `build`.
Existing Vercel `api/install.js` and `api/stats.js` handlers, Android app links, Spotify callback and legacy page paths are retained.
