(() => {
  const root = document.documentElement;
  const body = document.body;
  const themeToggle = document.getElementById('themeToggle');
  const menuButton = document.getElementById('menuButton');
  const mobileNav = document.getElementById('mobileNav');
  const backToTop = document.getElementById('backToTop');
  const toast = document.getElementById('toast');

  const releaseApi = 'https://api.github.com/repos/anshdeepofficial1/VYBE/releases/latest';
  const releaseFallback = 'https://github.com/anshdeepofficial1/VYBE/releases/latest';
  const defaultVersion = 'Latest';

  const systemDark = window.matchMedia && window.matchMedia('(prefers-color-scheme: dark)').matches;
  const storedTheme = localStorage.getItem('vybe-theme');
  root.dataset.theme = storedTheme || (systemDark ? 'dark' : 'light');

  function updateThemeMeta() {
    const meta = document.querySelector('meta[name="theme-color"]');
    if (meta) meta.setAttribute('content', root.dataset.theme === 'dark' ? '#171719' : '#f4f2ef');
  }

  function renderThemeIcon() {
    const icon = document.querySelector('[data-theme-icon]');
    if (!icon) return;
    const path = icon.querySelector('path');
    if (!path) return;
    if (root.dataset.theme === 'dark') {
      path.setAttribute('d', 'M12 3a1 1 0 0 1 1 1v1.4a1 1 0 1 1-2 0V4a1 1 0 0 1 1-1Zm0 13.6a1 1 0 0 1 1 1V20a1 1 0 1 1-2 0v-2.4a1 1 0 0 1 1-1Zm8-5.6a1 1 0 0 1 0 2h-2.4a1 1 0 1 1 0-2H20ZM6.4 12a1 1 0 0 1-1 1H3a1 1 0 1 1 0-2h2.4a1 1 0 0 1 1 1Zm9.26-5.86a1 1 0 0 1 1.42 0l1 1a1 1 0 0 1-1.42 1.42l-1-1a1 1 0 0 1 0-1.42ZM5.92 15.9a1 1 0 0 1 1.42 0l1 1a1 1 0 1 1-1.42 1.42l-1-1a1 1 0 0 1 0-1.42Zm12.16 1.42a1 1 0 0 1-1.42 0l-1-1a1 1 0 1 1 1.42-1.42l1 1a1 1 0 0 1 0 1.42ZM8.34 7.16a1 1 0 0 1-1.42 0l-1-1a1 1 0 0 1 1.42-1.42l1 1a1 1 0 0 1 0 1.42ZM12 7a5 5 0 1 1 0 10 5 5 0 0 1 0-10Z');
    } else {
      path.setAttribute('d', 'M12.5 2.2a9.8 9.8 0 1 0 9.3 13 8.2 8.2 0 0 1-9.3-13Z');
    }
  }

  updateThemeMeta();
  renderThemeIcon();

  themeToggle?.addEventListener('click', () => {
    root.dataset.theme = root.dataset.theme === 'dark' ? 'light' : 'dark';
    localStorage.setItem('vybe-theme', root.dataset.theme);
    updateThemeMeta();
    renderThemeIcon();
  });

  menuButton?.addEventListener('click', () => {
    const open = mobileNav?.classList.toggle('is-open');
    menuButton.setAttribute('aria-expanded', String(!!open));
    body.classList.toggle('menu-open', !!open);
  });

  window.addEventListener('resize', () => {
    if (window.innerWidth > 860 && mobileNav?.classList.contains('is-open')) {
      mobileNav.classList.remove('is-open');
      menuButton?.setAttribute('aria-expanded', 'false');
      body.classList.remove('menu-open');
    }
  });

  const currentPage = location.pathname.split('/').pop() || 'index.html';
  document.querySelectorAll('[data-nav]').forEach((link) => {
    const href = link.getAttribute('href') || '';
    const active = href === currentPage || (currentPage === '' && href === 'index.html');
    link.classList.toggle('active', active);
    if (active) link.setAttribute('aria-current', 'page');
  });

  const reduceMotion = window.matchMedia && window.matchMedia('(prefers-reduced-motion: reduce)').matches;
  if (!reduceMotion && 'IntersectionObserver' in window) {
    const observer = new IntersectionObserver((entries) => {
      entries.forEach((entry) => {
        if (entry.isIntersecting) {
          entry.target.classList.add('visible');
          observer.unobserve(entry.target);
        }
      });
    }, { threshold: .12, rootMargin: '0px 0px -40px 0px' });
    document.querySelectorAll('.reveal').forEach((el) => observer.observe(el));
  } else {
    document.querySelectorAll('.reveal').forEach((el) => el.classList.add('visible'));
  }

  const screenData = {
    home: {
      eyebrow: 'Made for your VYBE',
      title: 'Home',
      description: 'Personalized discovery with Quick Picks, mixes and recommendations based on your listening.'
    },
    search: {
      eyebrow: 'Fast discovery',
      title: 'Search',
      description: 'Find songs, albums, artists and releases quickly with a clean Material 3 discovery experience.'
    },
    player: {
      eyebrow: 'Synced playback',
      title: 'Player',
      description: 'Immersive playback with synced lyrics, queue controls and a focused now-playing experience.'
    }
  };

  const previewImage = document.getElementById('previewImage');
  const previewTitle = document.getElementById('previewTitle');
  const previewDescription = document.getElementById('previewDescription');
  const previewTabs = [...document.querySelectorAll('[data-preview]')];
  const previews = {
    home: ['Discover music', 'Quick Picks, new releases and recommendations based on your listening.', 'VYBE home screen'],
    search: ['Find your next favorite', 'Search the YouTube Music catalog for songs, albums and artists.', 'VYBE search screen'],
    player: ['Now playing', 'Artwork, synchronized lyrics and queue controls, all within reach.', 'VYBE full-screen music player']
  };
  previewTabs.forEach(tab => tab.addEventListener('click', () => {
    const key = tab.dataset.preview;
    if (!previews[key] || !previewImage) return;
    const [title, description, alt] = previews[key];
    previewImage.src = 'https://raw.githubusercontent.com/anshdeepofficial1/VYBE/main/docs/screenshots/vybe-' + key + '.png';
    previewImage.alt = alt;
    previewTitle.textContent = title;
    previewDescription.textContent = description;
    previewTabs.forEach(item => item.setAttribute('aria-pressed', String(item === tab)));
  }));

  const heroStage = document.querySelector('.hero-stage');
  const phoneButtons = Array.from(document.querySelectorAll('.phone-button'));
  const screenEyebrow = document.getElementById('screenEyebrow');
  const screenTitle = document.getElementById('screenTitle');
  const screenDescription = document.getElementById('screenDescription');

  function setActiveScreen(id) {
    if (!heroStage || !screenData[id]) return;
    heroStage.dataset.active = id;
    phoneButtons.forEach((button) => {
      const active = button.dataset.screenId === id;
      button.setAttribute('aria-pressed', String(active));
    });
    if (screenEyebrow) screenEyebrow.textContent = screenData[id].eyebrow;
    if (screenTitle) screenTitle.textContent = screenData[id].title;
    if (screenDescription) screenDescription.textContent = screenData[id].description;
  }

  if (heroStage && phoneButtons.length) {
    setActiveScreen('search');
    phoneButtons.forEach((button) => {
      button.addEventListener('mouseenter', () => {
        if (window.matchMedia('(hover: hover)').matches) setActiveScreen(button.dataset.screenId);
      });
      button.addEventListener('focus', () => setActiveScreen(button.dataset.screenId));
      button.addEventListener('click', () => setActiveScreen(button.dataset.screenId));
    });
  }

  backToTop?.addEventListener('click', () => window.scrollTo({ top: 0, behavior: reduceMotion ? 'auto' : 'smooth' }));
  const toggleFab = () => {
    if (!backToTop) return;
    backToTop.classList.toggle('visible', window.scrollY > 520 && window.innerWidth > 860);
  };
  toggleFab();
  window.addEventListener('scroll', toggleFab, { passive: true });
  window.addEventListener('resize', toggleFab);

  const faqSearch = document.getElementById('faqSearch');
  faqSearch?.addEventListener('input', () => {
    const term = faqSearch.value.trim().toLowerCase();
    document.querySelectorAll('.faq-item').forEach((item) => {
      const text = item.textContent.toLowerCase();
      item.hidden = !!term && !text.includes(term);
    });
  });

  function humanSize(bytes) {
    if (!Number.isFinite(bytes)) return 'Android APK';
    const mib = bytes / 1024 / 1024;
    return `${mib.toFixed(1)} MB`;
  }

  function formatDate(value) {
    if (!value) return 'Latest stable release';
    const d = new Date(value);
    return new Intl.DateTimeFormat(undefined, { day: 'numeric', month: 'short', year: 'numeric' }).format(d);
  }

  function showToast(message) {
    if (!toast || !message) return;
    toast.textContent = message;
    toast.classList.add('show');
    clearTimeout(showToast._timer);
    showToast._timer = setTimeout(() => toast.classList.remove('show'), 2200);
  }

  function simpleMarkdownToHtml(markdown) {
    if (!markdown) return '<p>No release notes were provided for this release.</p>';
    const lines = markdown.replace(/\r/g, '').split('\n');
    const blocks = [];
    let list = [];
    const flushList = () => {
      if (!list.length) return;
      blocks.push(`<ul>${list.map(item => `<li>${item}</li>`).join('')}</ul>`);
      list = [];
    };
    for (const rawLine of lines) {
      const line = rawLine.trim().replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;');
      if (!line) {
        flushList();
        continue;
      }
      if (/^[-*+]\s+/.test(line)) {
        list.push(line.replace(/^[-*+]\s+/, ''));
        continue;
      }
      flushList();
      if (/^#{1,6}\s+/.test(line)) {
        const level = Math.min(4, (line.match(/^#+/) || ['#'])[0].length + 1);
        blocks.push(`<h${level}>${line.replace(/^#{1,6}\s+/, '')}</h${level}>`);
      } else {
        blocks.push(`<p>${line}</p>`);
      }
    }
    flushList();
    return blocks.join('');
  }

  async function hydrateRelease() {
    const versionTargets = document.querySelectorAll('[data-version]');
    versionTargets.forEach((el) => { if (!el.textContent.trim()) el.textContent = defaultVersion; });

    try {
      const controller = new AbortController();
      const abortTimer = setTimeout(() => controller.abort(), 5000);
      const response = await fetch(releaseApi, {
        headers: { Accept: 'application/vnd.github+json' },
        signal: controller.signal
      });
      clearTimeout(abortTimer);
      if (!response.ok) throw new Error(`GitHub API ${response.status}`);
      const release = await response.json();

      const version = release.tag_name || defaultVersion;
      const assets = Array.isArray(release.assets) ? release.assets : [];
      const apkAsset = assets.find((asset) => /universal/i.test(asset.name) && /\.apk$/i.test(asset.name)) || assets.find((asset) => /\.apk$/i.test(asset.name) && !/arm64|armv7|armeabi|x86/i.test(asset.name)) || assets.find((asset) => /arm64/i.test(asset.name) && /\.apk$/i.test(asset.name)) || assets.find((asset) => /\.apk$/i.test(asset.name));
      const downloadUrl = apkAsset?.browser_download_url || release.html_url || releaseFallback;

      document.querySelectorAll('[data-download]').forEach((link) => {
        link.href = downloadUrl;
      });
      document.querySelectorAll('[data-version]').forEach((el) => {
        el.textContent = version;
      });
      const assetName = document.getElementById('assetName');
      if (assetName) assetName.textContent = apkAsset?.name || 'Android APK';
      const apkSize = document.getElementById('apkSize');
      if (apkSize) apkSize.textContent = humanSize(apkAsset?.size);
      const releaseDate = document.getElementById('releaseDate');
      if (releaseDate) releaseDate.textContent = formatDate(release.published_at);
      const notes = document.getElementById('releaseNotes');
      if (notes) notes.innerHTML = simpleMarkdownToHtml(release.body || '');
    } catch (error) {
      document.querySelectorAll('[data-version]').forEach((el) => {
        if (!el.textContent.trim() || /loading/i.test(el.textContent)) el.textContent = defaultVersion;
      });
      document.querySelectorAll('[data-download]').forEach((link) => { link.href = releaseFallback; });
      const assetName = document.getElementById('assetName');
      if (assetName && /checking/i.test(assetName.textContent)) assetName.textContent = 'Android APK';
      const apkSize = document.getElementById('apkSize');
      if (apkSize && /checking/i.test(apkSize.textContent)) apkSize.textContent = 'GitHub release';
      const releaseDate = document.getElementById('releaseDate');
      if (releaseDate && /loading|checking/i.test(releaseDate.textContent)) releaseDate.textContent = 'Latest stable release';
      const notes = document.getElementById('releaseNotes');
      if (notes && /loading/i.test(notes.textContent)) {
        notes.innerHTML = '<p>Release notes could not be loaded right now. Use the official GitHub release page for the latest details.</p>';
      }
      console.info('Using VYBE release fallback:', error.message);
    }
  }

  if ('requestIdleCallback' in window) {
    requestIdleCallback(() => hydrateRelease(), { timeout: 1800 });
  } else {
    setTimeout(hydrateRelease, 700);
  }

  document.querySelectorAll('a[href^="#"]').forEach((anchor) => {
    anchor.addEventListener('click', (event) => {
      const hash = anchor.getAttribute('href');
      if (!hash || hash === '#') return;
      const target = document.querySelector(hash);
      if (!target) return;
      event.preventDefault();
      target.scrollIntoView({ behavior: reduceMotion ? 'auto' : 'smooth', block: 'start' });
      if (mobileNav?.classList.contains('is-open')) {
        mobileNav.classList.remove('is-open');
        menuButton?.setAttribute('aria-expanded', 'false');
      }
    });
  });

  document.querySelectorAll('[data-download]').forEach((link) => {
    link.addEventListener('click', () => {
      if (window.innerWidth <= 860) showToast('Opening latest VYBE release…');
    });
  });
})();


/* VYBE relaunch gate. 24 December 2026, 20:00 Asia/Kolkata (UTC+05:30).
 * Shared across all Website pages; current content is restored automatically at launch.
 * This is a website countdown, not an APK publisher or a security boundary.
 */
(() => {
  const launchAt = new Date('2026-12-24T20:00:00+05:30').getTime();
  // Keep the required legal documents accessible from the countdown footer.
  const legalPage = /\/(privacy|terms)\.html$/.test(location.pathname);
  if (legalPage && new URLSearchParams(location.search).get('legal') === '1') return;
  if (Date.now() >= launchAt) return;
  const style = document.createElement('style');
  style.id = 'vybe-relaunch-styles';
  style.textContent = `
    html.vybe-counting-down, html.vybe-counting-down body { overflow: hidden !important; }
    #vybe-relaunch {
      --launch-green: #c3ff8a;
      position: fixed; inset: 0; z-index: 2147483647;
      display: flex; align-items: center; justify-content: center;
      padding: max(28px, env(safe-area-inset-top)) 22px max(30px, env(safe-area-inset-bottom));
      color: #f7fff2; background: #060b09; font-family: 'Google Sans', 'Segoe UI', system-ui, sans-serif;
      overflow: auto; isolation: isolate; text-align: center;
    }
    #vybe-relaunch, #vybe-relaunch * { box-sizing: border-box; }
    #vybe-relaunch::before {
      content: ''; position: absolute; inset: -20%; pointer-events: none;
      background: radial-gradient(ellipse at 50% 32%, rgba(92,230,134,.20), transparent 38%),
                  radial-gradient(ellipse at 12% 82%, rgba(114,156,255,.11), transparent 35%),
                  radial-gradient(ellipse at 86% 93%, rgba(66,141,99,.12), transparent 38%);
      z-index: -2;
    }
    #vybe-relaunch::after {
      content: ''; position: absolute; inset: 0; pointer-events: none; opacity: .25; z-index: -1;
      background-image: linear-gradient(rgba(174,255,194,.08) 1px, transparent 1px),
                        linear-gradient(90deg, rgba(174,255,194,.08) 1px, transparent 1px);
      background-size: 64px 64px;
      mask-image: linear-gradient(to bottom, transparent, #000 18%, #000 75%, transparent);
    }
    #vybe-relaunch .launch-body { width: min(850px,100%); margin: auto; position: relative; }
    #vybe-relaunch .launch-top { display: flex; justify-content: center; align-items: center; gap: 11px; margin-bottom: clamp(32px,6vh,66px); }
    #vybe-relaunch .launch-logo { display: inline-grid; place-items: center; width: 53px; height: 53px; border: 1px solid rgba(200,255,214,.35); border-radius: 17px; background: rgba(172,255,182,.09); box-shadow: 0 0 40px rgba(150,255,169,.1); }
    #vybe-relaunch .launch-logo img { width: 40px; height: 40px; border-radius: 10px; object-fit: contain; }
    #vybe-relaunch .launch-wordmark { font-size: 24px; letter-spacing: -.065em; font-weight: 900; }
    #vybe-relaunch .launch-pill { display: inline-flex; align-items: center; gap: 9px; padding: 8px 15px; border: 1px solid rgba(191,255,183,.22); border-radius: 999px; font-size: 11px; letter-spacing: .22em; text-transform: uppercase; color: var(--launch-green); background: rgba(127,226,145,.07); font-weight: 800; }
    #vybe-relaunch .launch-dot { width: 7px; height: 7px; border-radius: 50%; background: var(--launch-green); box-shadow: 0 0 14px var(--launch-green); }
    #vybe-relaunch h1 { font-size: clamp(46px, 8vw, 106px); letter-spacing: -.075em; line-height: .97; font-weight: 850; margin: 24px auto 16px; max-width: 810px; }
    #vybe-relaunch h1 em { font-style: normal; color: var(--launch-green); }
    #vybe-relaunch .launch-lead { color: #b0beb2; font-size: clamp(15px, 2vw, 19px); max-width: 530px; margin: 0 auto 35px; line-height: 1.65; }
    #vybe-relaunch .launch-clock { display: grid; grid-template-columns: repeat(4, minmax(0,1fr)); gap: clamp(7px,1.4vw,15px); margin: 0 auto 24px; max-width: 660px; }
    #vybe-relaunch .launch-segment { background: linear-gradient(150deg,rgba(232,255,232,.085),rgba(168,231,181,.035)); border: 1px solid rgba(195,255,196,.17); border-radius: clamp(14px,2vw,24px); padding: clamp(14px,3vw,26px) 6px 17px; }
    #vybe-relaunch .launch-number { display: block; font-size: clamp(28px, 6vw, 65px); font-weight: 800; letter-spacing: -.06em; line-height: 1.15; font-variant-numeric: tabular-nums; }
    #vybe-relaunch .launch-label { display: block; margin-top: 8px; font-size: clamp(9px,1.6vw,12px); text-transform: uppercase; letter-spacing: .14em; color: #a5bba8; font-weight: 750; }
    #vybe-relaunch .launch-date { font-size: 14px; font-weight: 650; letter-spacing: .02em; color: #e2f4df; }
    #vybe-relaunch .launch-date small { display: block; margin-top: 7px; font-size: 12px; font-weight: 400; color: #8eaa97; }
    #vybe-relaunch .launch-bottom { display: flex; justify-content: center; align-items: center; gap: 18px; flex-wrap: wrap; margin-top: clamp(36px,7vh,74px); color: #91a897; font-size: 12px; }
    #vybe-relaunch .launch-bottom a { color: #bfe8bd; text-decoration: none; border-bottom: 1px solid rgba(191,232,189,.35); padding-bottom: 2px; }
    #vybe-relaunch .launch-bottom a:hover, #vybe-relaunch .launch-bottom a:focus-visible { color: white; }
    @media (max-width: 430px) {
      #vybe-relaunch { padding-inline: 16px; }
      #vybe-relaunch .launch-top { margin-bottom: 28px; }
      #vybe-relaunch h1 { font-size: clamp(43px, 12vw, 62px); }
      #vybe-relaunch .launch-segment { padding: 15px 4px 12px; }
      #vybe-relaunch .launch-lead { margin-bottom: 27px; }
      #vybe-relaunch .launch-label { letter-spacing: .08em; }
      #vybe-relaunch .launch-bottom { margin-top: 33px; }
    }
    @media (prefers-reduced-motion: reduce) { #vybe-relaunch * { animation: none !important; transition: none !important; } }
  `;
  const gate = document.createElement('section');
  gate.id = 'vybe-relaunch';
  gate.setAttribute('role','region');
  gate.setAttribute('aria-label','VYBE relaunch countdown');
  gate.innerHTML = `
    <div class="launch-body">
      <div class="launch-top">
        <span class="launch-logo"><img src="favicon-512.png" alt="" width="40" height="40"></span>
        <span class="launch-wordmark">VYBE</span>
      </div>
      <div class="launch-pill"><span class="launch-dot"></span> The next era of music</div>
      <h1>Something new<br>is <em>coming.</em></h1>
      <p class="launch-lead">A fresh VYBE experience is on its way. The countdown to our relaunch has begun.</p>
      <div class="launch-clock" role="timer" aria-label="Time remaining until launch">
        <div class="launch-segment"><span class="launch-number" id="vybe-days">00</span><span class="launch-label">Days</span></div>
        <div class="launch-segment"><span class="launch-number" id="vybe-hours">00</span><span class="launch-label">Hours</span></div>
        <div class="launch-segment"><span class="launch-number" id="vybe-minutes">00</span><span class="launch-label">Minutes</span></div>
        <div class="launch-segment"><span class="launch-number" id="vybe-seconds">00</span><span class="launch-label">Seconds</span></div>
      </div>
      <div class="launch-date">24 December 2026 · 8:00 PM IST<small>The VYBE website reopens automatically at launch time.</small></div>
      <div class="launch-bottom">
        <span>Made for people who live for music.</span>
        <a href="https://github.com/anshdeepofficial1/VYBE" target="_blank" rel="noopener noreferrer">Follow development</a>
        <a href="privacy.html?legal=1">Privacy</a>
      </div>
    </div>
  `;
  style.textContent += '#vybe-relaunch .launch-clock{user-select:none}';
  document.head.appendChild(style);
  document.documentElement.classList.add('vybe-counting-down');
  document.body.appendChild(gate);
  const values = ['days', 'hours', 'minutes', 'seconds'].map(k => document.getElementById('vybe-' + k));
  const pad = n => String(n).padStart(2, '0');
  const release = () => {
    window.clearInterval(interval);
    document.documentElement.classList.remove('vybe-counting-down');
    gate.remove(); style.remove();
    document.title = document.title.replace(/^VYBE Relaunch Countdown \| /, '');
  };
  const tick = () => {
    const remaining = launchAt - Date.now();
    if (remaining <= 0) { release(); return; }
    const seconds = Math.floor(remaining / 1000);
    [Math.floor(seconds / 86400), Math.floor(seconds % 86400 / 3600),
      Math.floor(seconds % 3600 / 60), seconds % 60]
      .forEach((value, i) => { if (values[i]) values[i].textContent = pad(value); });
  };
  document.title = 'VYBE Relaunch Countdown | ' + document.title;
  const interval = window.setInterval(tick, 1000);
  document.addEventListener('visibilitychange', tick);
  tick();
})();
