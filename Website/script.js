(() => {
  const RELEASE_API = 'https://api.github.com/repos/anshdeepofficial1/VYBE/releases/latest';
  const RELEASE_FALLBACK = 'https://github.com/anshdeepofficial1/VYBE/releases/latest';
  const LAUNCH_TARGET_MS = new Date('2026-12-17T20:00:00+05:30').getTime();

  const WORLDS = {
    doom: {
      name: 'Doom',
      fullName: 'Doctor Doom',
      accent: '#10b981',
      skyTop: '#020906',
      skyBot: '#0b2b1c',
      hill1: '#092116',
      hill2: '#05140d',
      pathCol: '#34d399',
      orb: '#6ee7b7',
      desc: 'Latverian emerald palette lock across every screen, arcane rings, chromatic glitch bursts and matching home-screen icon.',
      stops: ['#d1fae5', '#34d399', '#059669']
    },
    gotham: {
      name: 'Gotham',
      fullName: 'Gotham Noir',
      accent: '#facc15',
      skyTop: '#05060a',
      skyBot: '#151924',
      hill1: '#12151f',
      hill2: '#0a0c12',
      pathCol: '#fde047',
      orb: '#fef08a',
      desc: 'Charcoal skyline silhouettes, gentle rain streaks, sweeping searchlights, lightning strikes and golden accents.',
      stops: ['#f8fafc', '#94a3b8', '#facc15']
    },
    winter: {
      name: 'Winter',
      fullName: 'Winter & Aurora',
      accent: '#38bdf8',
      skyTop: '#040d1a',
      skyBot: '#0e3459',
      hill1: '#113a61',
      hill2: '#08223d',
      pathCol: '#bae6fd',
      orb: '#e0f2fe',
      desc: 'Falling snow particles, northern lights ribbons and crisp icy chrome branding.',
      stops: ['#ffffff', '#bae6fd', '#38bdf8']
    },
    spider: {
      name: 'Spider-Verse',
      fullName: 'Spider-Verse',
      accent: '#f43f5e',
      skyTop: '#0d061c',
      skyBot: '#210e3f',
      hill1: '#281144',
      hill2: '#140928',
      pathCol: '#fb7185',
      orb: '#38bdf8',
      desc: 'Halftone bursts, shooting web strands and CMYK chromatic split typography.',
      stops: ['#ffffff', '#f8fafc']
    },
    dune: {
      name: 'Dune',
      fullName: 'Dune: Arrakis',
      accent: '#f59e0b',
      skyTop: '#120803',
      skyBot: '#3b1e0c',
      hill1: '#2e1709',
      hill2: '#1a0c04',
      pathCol: '#fbbf24',
      orb: '#fde68a',
      desc: 'Dark Arrakis twilight sands, orbital astrolabe rings and warm bronze accents.',
      stops: ['#fef3c7', '#f59e0b', '#b45309']
    },
    pandora: {
      name: 'Pandora',
      fullName: 'Pandora Glow',
      accent: '#22d3ee',
      skyTop: '#020c14',
      skyBot: '#093246',
      hill1: '#0a3347',
      hill2: '#061a29',
      pathCol: '#67e8f9',
      orb: '#a78bfa',
      desc: 'Bioluminescent cyan and violet woodsprite spores floating across twilight valleys.',
      stops: ['#e0f7fa', '#22d3ee', '#818cf8']
    },
    galactic: {
      name: 'Galactic',
      fullName: 'Galactic Empire',
      accent: '#93c5fd',
      skyTop: '#02040a',
      skyBot: '#0d1c38',
      hill1: '#122140',
      hill2: '#081022',
      pathCol: '#bfdbfe',
      orb: '#e0f2fe',
      desc: 'Deep-space starfield depth, warp streaks and imperial holographic HUD styling.',
      stops: ['#ffffff', '#dbeafe', '#60a5fa']
    }
  };

  let selectedWorld = localStorage.getItem('vybe-cinema-world') || 'doom';
  if (!WORLDS[selectedWorld]) selectedWorld = 'doom';
  let selectedIcon = selectedWorld;
  let phoneTab = 'player';
  let currentStage = 0;
  let targetCam = 0;
  let smoothCam = 0;
  let animTick = 0;
  let lightningAlpha = 0;
  let phonePlaying = true;
  let phoneProg = 0.36;
  let audioOn = false;
  let audioCtx = null;
  let gainNode = null;
  let osc1 = null;
  let osc2 = null;

  const rainDrops = Array.from({ length: 68 }, (_, i) => ({
    x: (i * 97) % 1000 / 1000,
    y: (i * 53) % 1000 / 1000,
    speed: 0.012 + (i % 5) * 0.004,
    len: 14 + (i % 4) * 6
  }));

  const spores = Array.from({ length: 42 }, (_, i) => ({
    x: (i * 131) % 1000 / 1000,
    y: (i * 71) % 1000 / 1000,
    r: 1.4 + (i % 3) * 0.9,
    vx: ((i % 7) - 3) * 0.00018,
    vy: -(0.00035 + (i % 5) * 0.00015)
  }));

  const wordmarkImg = new Image();
  let wordmarkLoaded = false;
  wordmarkImg.onload = () => {
    wordmarkLoaded = true;
    drawHeaderWordmark();
    drawIconBench();
    drawEndPhone();
  };
  wordmarkImg.src = 'assets/vybe-wordmark.png';

  function hexToRgb(hex) {
    const n = parseInt(hex.replace('#', ''), 16);
    return [(n >> 16) & 255, (n >> 8) & 255, n & 255];
  }
  function lerpColor(c1, c2, t) {
    const a = hexToRgb(c1), b = hexToRgb(c2);
    return `rgb(${Math.round(a[0] + (b[0] - a[0]) * t)},${Math.round(a[1] + (b[1] - a[1]) * t)},${Math.round(a[2] + (b[2] - a[2]) * t)})`;
  }

  function applyWorldBodyClass(id) {
    Object.keys(WORLDS).forEach(k => document.body.classList.remove('theme-' + k));
    document.body.classList.add('theme-' + id);
    const qt = document.getElementById('quickWorldLabel');
    if (qt) qt.textContent = id === 'doom' ? 'Switch: Gotham' : 'Switch: Doom';
  }

  function drawWordmarkOn(ctx, x, y, w, h, paintFn, dx = 0, dy = 0) {
    if (!wordmarkLoaded) return;
    const off = document.createElement('canvas');
    off.width = Math.max(2, Math.ceil(w * 2));
    off.height = Math.max(2, Math.ceil(h * 2));
    const octx = off.getContext('2d');
    octx.drawImage(wordmarkImg, 0, 0, off.width, off.height);
    octx.globalCompositeOperation = 'source-in';
    paintFn(octx, off.width, off.height);
    ctx.drawImage(off, x + dx, y + dy, w, h);
  }

  function drawHeaderWordmark() {
    const c = document.getElementById('headerLogoCanvas');
    if (!c) return;
    const ctx = c.getContext('2d');
    ctx.clearRect(0, 0, c.width, c.height);
    const wObj = WORLDS[selectedWorld];
    if (selectedWorld === 'spider') {
      drawWordmarkOn(ctx, 6, 6, c.width - 12, c.height - 12, (o, w, h) => { o.fillStyle = '#06b6d4'; o.fillRect(0, 0, w, h); }, -2, -1);
      drawWordmarkOn(ctx, 6, 6, c.width - 12, c.height - 12, (o, w, h) => { o.fillStyle = '#f43f5e'; o.fillRect(0, 0, w, h); }, 2, 1);
    }
    drawWordmarkOn(ctx, 6, 6, c.width - 12, c.height - 12, (o, w, h) => {
      const g = o.createLinearGradient(0, 0, w, h);
      wObj.stops.forEach((col, i) => g.addColorStop(i / Math.max(1, wObj.stops.length - 1), col));
      o.fillStyle = g;
      o.fillRect(0, 0, w, h);
    });
  }

  window.openDrawer = () => {
    document.getElementById('drawerBackdrop')?.classList.add('is-open');
    document.getElementById('navDrawer')?.classList.add('is-open');
  };
  window.closeDrawer = () => {
    document.getElementById('drawerBackdrop')?.classList.remove('is-open');
    document.getElementById('navDrawer')?.classList.remove('is-open');
  };
  window.scrollToStage = (idx) => {
    const track = document.getElementById('scrollTrack');
    if (!track) return;
    const maxScroll = Math.max(1, track.offsetHeight - window.innerHeight);
    window.scrollTo({ top: (idx / 6) * maxScroll, behavior: 'smooth' });
  };
  window.jumpFromDrawer = (idx) => {
    window.closeDrawer();
    window.scrollToStage(idx);
  };

  window.toggleDoomGotham = () => {
    window.selectWorld(selectedWorld === 'doom' ? 'gotham' : 'doom');
  };

  window.toggleAmbientAudio = () => {
    audioOn = !audioOn;
    document.getElementById('audioToggleBtn')?.classList.toggle('is-playing', audioOn);
    const lbl = document.getElementById('audioBtnLabel');
    if (lbl) lbl.textContent = audioOn ? 'Audio active' : 'Enable audio';
    if (audioOn) {
      if (!audioCtx) {
        audioCtx = new (window.AudioContext || window.webkitAudioContext)();
        const filter = audioCtx.createBiquadFilter();
        filter.type = 'lowpass';
        filter.frequency.value = 320;
        gainNode = audioCtx.createGain();
        gainNode.gain.value = 0.04;
        osc1 = audioCtx.createOscillator();
        osc2 = audioCtx.createOscillator();
        osc1.type = 'sine';
        osc2.type = 'triangle';
        osc1.frequency.value = 146.83;
        osc2.frequency.value = 220.00;
        osc1.connect(filter);
        osc2.connect(filter);
        filter.connect(gainNode);
        gainNode.connect(audioCtx.destination);
        osc1.start();
        osc2.start();
      }
      if (audioCtx.state === 'suspended') audioCtx.resume();
      gainNode.gain.setTargetAtTime(0.04, audioCtx.currentTime, 0.25);
    } else if (gainNode && audioCtx) {
      gainNode.gain.setTargetAtTime(0.0001, audioCtx.currentTime, 0.2);
    }
  };

  function updateAmbientChord(stage) {
    if (!audioOn || !osc1 || !osc2 || !audioCtx) return;
    const pairs = [[146.83, 220.00], [164.81, 246.94], [130.81, 196.00], [174.61, 261.63], [146.83, 220.00], [196.00, 293.66], [146.83, 293.66]];
    const [f1, f2] = pairs[stage % pairs.length];
    osc1.frequency.setTargetAtTime(f1, audioCtx.currentTime, 0.6);
    osc2.frequency.setTargetAtTime(f2, audioCtx.currentTime, 0.6);
  }

  window.selectWorld = (id) => {
    if (!WORLDS[id]) return;
    selectedWorld = id;
    selectedIcon = id;
    localStorage.setItem('vybe-cinema-world', id);
    const w = WORLDS[id];
    applyWorldBodyClass(id);
    const wd = document.getElementById('worldDesc');
    if (wd) wd.textContent = w.desc;
    document.querySelectorAll('.world-pill').forEach(p => p.classList.toggle('is-selected', p.dataset.world === id));
    updateIconPairingLabel();
    drawHeaderWordmark();
    drawEndPhone();
  };

  window.selectBenchIcon = (id) => {
    if (!WORLDS[id]) return;
    selectedIcon = id;
    updateIconPairingLabel();
  };

  function updateIconPairingLabel() {
    document.querySelectorAll('.icon-tile').forEach(t => t.classList.toggle('is-active', t.dataset.icon === selectedIcon));
    const lbl = document.getElementById('iconPairText');
    if (lbl) lbl.textContent = `Active Pairing: ${WORLDS[selectedWorld].fullName} Theme + ${WORLDS[selectedIcon].name} Icon`;
  }

  window.setPhoneTab = (tab) => {
    phoneTab = tab;
    document.querySelectorAll('.phone-tab').forEach(b => b.classList.toggle('is-active', b.dataset.ptab === tab));
    drawEndPhone();
  };

  function drawIconBench() {
    Object.entries(WORLDS).forEach(([id, w]) => {
      const c = document.getElementById('benchIcon-' + id);
      if (!c) return;
      const ctx = c.getContext('2d');
      const S = c.width;
      ctx.clearRect(0, 0, S, S);
      const g = ctx.createLinearGradient(0, 0, S, S);
      g.addColorStop(0, w.skyBot);
      g.addColorStop(1, w.skyTop);
      ctx.fillStyle = g;
      ctx.fillRect(0, 0, S, S);
      const lw = S * 0.75, lh = lw / 1.98, lx = (S - lw) / 2, ly = (S - lh) / 2;
      if (id === 'spider') {
        drawWordmarkOn(ctx, lx, ly, lw, lh, (o, ow, oh) => { o.fillStyle = '#06b6d4'; o.fillRect(0, 0, ow, oh); }, -2, -1);
        drawWordmarkOn(ctx, lx, ly, lw, lh, (o, ow, oh) => { o.fillStyle = '#f43f5e'; o.fillRect(0, 0, ow, oh); }, 2, 1);
      }
      drawWordmarkOn(ctx, lx, ly, lw, lh, (o, ow, oh) => {
        const lg = o.createLinearGradient(0, 0, ow, oh);
        w.stops.forEach((col, i) => lg.addColorStop(i / Math.max(1, w.stops.length - 1), col));
        o.fillStyle = lg;
        o.fillRect(0, 0, ow, oh);
      });
    });
  }

  function renderLandscape() {
    const c = document.getElementById('landscapeCanvas');
    if (!c) return;
    const dpr = Math.min(window.devicePixelRatio || 1, 2);
    const W = window.innerWidth, H = window.innerHeight;
    if (c.width !== Math.round(W * dpr) || c.height !== Math.round(H * dpr)) {
      c.width = Math.round(W * dpr);
      c.height = Math.round(H * dpr);
    }
    const ctx = c.getContext('2d');
    ctx.setTransform(dpr, 0, 0, dpr, 0, 0);

    smoothCam += (targetCam - smoothCam) * 0.08;
    const wObj = WORLDS[selectedWorld];

    const sky = ctx.createLinearGradient(0, 0, 0, H);
    sky.addColorStop(0, wObj.skyTop);
    sky.addColorStop(0.58, lerpColor(wObj.skyTop, wObj.skyBot, 0.7));
    sky.addColorStop(1, wObj.skyBot);
    ctx.fillStyle = sky;
    ctx.fillRect(0, 0, W, H);

    // Ambient celestial core (Latverian Eclipse or Gotham Searchlight Moon)
    const orbX = W * (0.8 - smoothCam * 0.014);
    const orbY = H * (0.27 - smoothCam * 0.009);
    const orbR = Math.min(W, H) * 0.23;
    const orbGrad = ctx.createRadialGradient(orbX, orbY, orbR * 0.1, orbX, orbY, orbR);
    orbGrad.addColorStop(0, wObj.orb + 'b0');
    orbGrad.addColorStop(0.45, wObj.accent + '44');
    orbGrad.addColorStop(1, 'transparent');
    ctx.fillStyle = orbGrad;
    ctx.beginPath();
    ctx.arc(orbX, orbY, orbR, 0, Math.PI * 2);
    ctx.fill();

    // Gotham sweeping searchlight beam
    if (selectedWorld === 'gotham') {
      const sweep = Math.sin(animTick * 0.014) * 0.34;
      ctx.save();
      ctx.translate(W * 0.22, H * 0.74);
      ctx.rotate(sweep - 0.35);
      const beam = ctx.createLinearGradient(0, 0, 0, -H * 0.9);
      beam.addColorStop(0, 'rgba(250, 204, 21, 0.22)');
      beam.addColorStop(1, 'rgba(250, 204, 21, 0)');
      ctx.fillStyle = beam;
      ctx.beginPath();
      ctx.moveTo(-14, 0);
      ctx.lineTo(-W * 0.16, -H * 0.9);
      ctx.lineTo(W * 0.16, -H * 0.9);
      ctx.lineTo(14, 0);
      ctx.closePath();
      ctx.fill();
      ctx.restore();

      if (animTick % 260 === 120) lightningAlpha = 0.22;
      if (lightningAlpha > 0.005) {
        ctx.fillStyle = `rgba(254, 240, 138, ${lightningAlpha})`;
        ctx.fillRect(0, 0, W, H);
        lightningAlpha *= 0.86;
      }
    }

    const horizonY = H * (0.61 + Math.sin(smoothCam * 0.45) * 0.028);

    if (selectedWorld === 'gotham') {
      // Gotham Art-Deco Skyline Silhouette
      ctx.fillStyle = wObj.hill1;
      const cols = Math.ceil(W / 44) + 1;
      for (let i = 0; i < cols; i++) {
        const bx = i * 44;
        const bh = 70 + ((i * 67) % 130) + Math.sin(i + smoothCam * 0.2) * 18;
        ctx.fillRect(bx, horizonY - bh + 60, 42, H - (horizonY - bh + 60));
        ctx.fillStyle = 'rgba(250, 204, 21, 0.18)';
        for (let wy = horizonY - bh + 72; wy < horizonY + 30; wy += 18) {
          if ((i + wy) % 3 === 0) ctx.fillRect(bx + 10, wy, 5, 8);
          if ((i + wy) % 5 === 0) ctx.fillRect(bx + 24, wy, 5, 8);
        }
        ctx.fillStyle = wObj.hill1;
      }
      ctx.fillStyle = wObj.hill2;
      ctx.fillRect(0, horizonY + 36, W, H - horizonY);
    } else {
      function drawRidge(baseY, amp, freq, col, offset, spires) {
        ctx.fillStyle = col;
        ctx.beginPath();
        ctx.moveTo(0, H);
        for (let x = 0; x <= W; x += 22) {
          const nx = x / W;
          let y = baseY - Math.sin(nx * freq + offset + smoothCam * 0.25) * amp
                        - Math.cos(nx * freq * 2.1 - offset) * (amp * 0.35);
          if (spires) {
            y -= (Math.exp(-Math.pow((nx - 0.18) * 6.5, 2)) + Math.exp(-Math.pow((nx - 0.82) * 6.5, 2))) * (amp * 1.65);
          }
          ctx.lineTo(x, y);
        }
        ctx.lineTo(W, H);
        ctx.closePath();
        ctx.fill();
      }
      drawRidge(horizonY - 26, 36 + smoothCam * 5, 4.2, wObj.hill1, 0.6, true);
      drawRidge(horizonY + 14, 30 + smoothCam * 6, 3.1, wObj.hill2, 2.2, smoothCam > 3.5);
    }

    // Glowing arcane river / road
    const pathGrad = ctx.createLinearGradient(0, horizonY - 12, 0, H);
    pathGrad.addColorStop(0, wObj.pathCol + '66');
    pathGrad.addColorStop(1, wObj.accent + '22');
    ctx.fillStyle = pathGrad;
    ctx.beginPath();
    const sway = Math.sin(smoothCam * 0.9) * (W * 0.032);
    ctx.moveTo(W * 0.49 + sway * 0.2, horizonY - 10);
    ctx.bezierCurveTo(W * 0.56 + sway, H * 0.72, W * 0.42 - sway, H * 0.85, W * 0.64, H);
    ctx.lineTo(W * 0.36, H);
    ctx.bezierCurveTo(W * 0.38 - sway, H * 0.84, W * 0.51 + sway, H * 0.72, W * 0.48 + sway * 0.2, horizonY - 10);
    ctx.closePath();
    ctx.fill();

    // Atmospheric rain (Gotham) or arcane drifting spores (Doom/others)
    if (selectedWorld === 'gotham') {
      ctx.strokeStyle = 'rgba(226, 232, 240, 0.22)';
      ctx.lineWidth = 1;
      ctx.beginPath();
      rainDrops.forEach(d => {
        d.y = (d.y + d.speed) % 1;
        const rx = d.x * W;
        const ry = d.y * H;
        ctx.moveTo(rx, ry);
        ctx.lineTo(rx - 3, ry + d.len);
      });
      ctx.stroke();
    } else {
      ctx.fillStyle = wObj.accent + '55';
      spores.forEach(s => {
        s.x = (s.x + s.vx + 1) % 1;
        s.y = (s.y + s.vy + 1) % 1;
        ctx.beginPath();
        ctx.arc(s.x * W, s.y * H, s.r, 0, Math.PI * 2);
        ctx.fill();
      });
    }
  }

  function drawRadarOrb() {
    const c = document.getElementById('radarOrbCanvas');
    if (!c) return;
    const ctx = c.getContext('2d');
    const S = c.width, cx = S / 2, cy = S / 2;
    ctx.clearRect(0, 0, S, S);
    const acc = WORLDS[selectedWorld].accent;
    for (let i = 0; i < 3; i++) {
      const p = ((animTick * 0.012) + i / 3) % 1;
      ctx.strokeStyle = acc;
      ctx.globalAlpha = (1 - p) * 0.52;
      ctx.lineWidth = 1.8;
      ctx.beginPath();
      ctx.arc(cx, cy, 28 + p * 105, 0, Math.PI * 2);
      ctx.stroke();
    }
    ctx.globalAlpha = 1;
    for (let b = 0; b < 9; b++) {
      const bh = 16 + Math.abs(Math.sin(animTick * 0.065 + b * 0.7)) * 48;
      ctx.fillStyle = acc;
      ctx.beginPath();
      ctx.roundRect(cx - 54 + b * 12, cy - bh / 2, 6, bh, 3);
      ctx.fill();
    }
  }

  function drawEndPhone() {
    const c = document.getElementById('endPhoneCanvas');
    if (!c) return;
    const dpr = Math.min(window.devicePixelRatio || 1, 2);
    const W = Math.max(240, c.clientWidth || 270);
    const H = Math.max(260, c.clientHeight || 320);
    if (c.width !== Math.round(W * dpr) || c.height !== Math.round(H * dpr)) {
      c.width = Math.round(W * dpr);
      c.height = Math.round(H * dpr);
    }
    const ctx = c.getContext('2d');
    ctx.setTransform(dpr, 0, 0, dpr, 0, 0);
    const w = WORLDS[selectedWorld];
    const bg = ctx.createLinearGradient(0, 0, 0, H);
    bg.addColorStop(0, w.skyTop);
    bg.addColorStop(1, w.skyBot);
    ctx.fillStyle = bg;
    ctx.fillRect(0, 0, W, H);
    drawWordmarkOn(ctx, 16, 16, 62, 31, (o, ow, oh) => { o.fillStyle = w.orb; o.fillRect(0, 0, ow, oh); });
    ctx.fillStyle = w.accent;
    ctx.font = '600 12px system-ui, sans-serif';
    ctx.textAlign = 'right';
    ctx.fillText(w.fullName, W - 16, 35);

    if (phoneTab === 'opening') {
      const lw = W * 0.56, lh = lw / 1.98;
      ctx.strokeStyle = w.accent + '66';
      ctx.beginPath(); ctx.arc(W / 2, H * 0.48, 62, 0, Math.PI * 2); ctx.stroke();
      drawWordmarkOn(ctx, (W - lw) / 2, H * 0.46 - lh / 2, lw, lh, (o, ow, oh) => { o.fillStyle = '#ffffff'; o.fillRect(0, 0, ow, oh); });
      ctx.fillStyle = '#d4e8e3'; ctx.textAlign = 'center';
      ctx.fillText('Your Music, Your Way', W / 2, H * 0.64);
      return;
    }
    if (phoneTab === 'radar') {
      for (let r = 0; r < 3; r++) {
        const ph = ((animTick * 0.015) + r / 3) % 1;
        ctx.strokeStyle = w.accent; ctx.globalAlpha = (1 - ph) * 0.5;
        ctx.beginPath(); ctx.arc(W / 2, H * 0.48, 20 + ph * 68, 0, Math.PI * 2); ctx.stroke();
      }
      ctx.globalAlpha = 1; ctx.fillStyle = '#ffffff'; ctx.textAlign = 'center';
      ctx.fillText('Listening via VYBE Radar', W / 2, H * 0.78);
      return;
    }
    if (phoneTab === 'library') {
      ctx.textAlign = 'left'; ctx.fillStyle = '#ffffff'; ctx.font = '600 14px system-ui, sans-serif';
      ctx.fillText('Offline Downloads & Queue', 16, 76);
      ['MEDUSA (Super Slowed)', '52 Bars — Karan Aujla', 'Softly — Genre Auto-Queue'].forEach((t, i) => {
        const ry = 94 + i * 62;
        ctx.fillStyle = 'rgba(255,255,255,0.08)';
        ctx.beginPath(); ctx.roundRect(16, ry, W - 32, 50, 12); ctx.fill();
        ctx.fillStyle = '#ffffff'; ctx.font = '500 12px system-ui, sans-serif';
        ctx.fillText(t, 28, ry + 30);
      });
      return;
    }
    ctx.fillStyle = 'rgba(255,255,255,0.08)';
    ctx.beginPath(); ctx.roundRect(W / 2 - 58, 62, 116, 116, 18); ctx.fill();
    for (let b = 0; b < 7; b++) {
      const bh = 16 + Math.abs(Math.sin(animTick * 0.08 + b)) * 62;
      ctx.fillStyle = b % 2 === 0 ? w.accent : '#ffffff';
      ctx.beginPath(); ctx.roundRect(W / 2 - 42 + b * 13, 162 - bh, 8, bh, 4); ctx.fill();
    }
    ctx.fillStyle = '#ffffff'; ctx.textAlign = 'center'; ctx.font = '600 14px system-ui, sans-serif';
    ctx.fillText('MEDUSA (Super Slowed)', W / 2, 206);
    ctx.fillStyle = '#b9d4ce'; ctx.font = '400 12px system-ui, sans-serif';
    ctx.fillText('Synced Lyrics • Ambient Overlay', W / 2, 224);
    ctx.fillStyle = 'rgba(255,255,255,0.18)';
    ctx.beginPath(); ctx.roundRect(22, 244, W - 44, 4, 2); ctx.fill();
    ctx.fillStyle = w.accent;
    ctx.beginPath(); ctx.roundRect(22, 244, (W - 44) * phoneProg, 4, 2); ctx.fill();
    ctx.fillStyle = w.accent;
    ctx.beginPath(); ctx.roundRect(W / 2 - 64, 264, 128, 34, 17); ctx.fill();
    ctx.fillStyle = '#04120c'; ctx.font = '700 12px system-ui, sans-serif';
    ctx.fillText(phonePlaying ? 'Pause session' : 'Play session', W / 2, 285);
  }

  function updateCountdown() {
    const dEl = document.getElementById('cdDays');
    if (!dEl) return;
    const diff = LAUNCH_TARGET_MS - Date.now();
    if (diff <= 0) {
      const h = document.getElementById('countdownHeading');
      if (h) h.textContent = 'Live now • Launched 17 December 2026 at 8:00 PM IST';
      ['cdDays', 'cdHours', 'cdMins', 'cdSecs'].forEach(id => { const el = document.getElementById(id); if (el) el.textContent = '00'; });
      return;
    }
    const s = Math.floor(diff / 1000);
    document.getElementById('cdDays').textContent = String(Math.floor(s / 86400)).padStart(2, '0');
    document.getElementById('cdHours').textContent = String(Math.floor((s % 86400) / 3600)).padStart(2, '0');
    document.getElementById('cdMins').textContent = String(Math.floor((s % 3600) / 60)).padStart(2, '0');
    document.getElementById('cdSecs').textContent = String(s % 60).padStart(2, '0');
  }

  function updateScrollStage() {
    const track = document.getElementById('scrollTrack');
    if (!track) return;
    const maxScroll = Math.max(1, track.offsetHeight - window.innerHeight);
    targetCam = Math.max(0, Math.min(1, window.scrollY / maxScroll)) * 6;
    const stageIdx = Math.min(6, Math.max(0, Math.round(targetCam)));
    if (stageIdx !== currentStage) {
      currentStage = stageIdx;
      document.querySelectorAll('.milestone').forEach(el => {
        const s = Number(el.dataset.stage);
        el.classList.toggle('is-active', s === stageIdx);
        el.classList.toggle('is-above', s < stageIdx);
      });
      document.querySelectorAll('.rail-item').forEach(item => item.classList.toggle('is-active', Number(item.dataset.rail) === stageIdx));
      document.getElementById('storeBar')?.classList.toggle('is-hidden', stageIdx === 6);
      updateAmbientChord(stageIdx);
    }
    document.querySelectorAll('.rail-fill').forEach((fill, idx) => {
      const local = Math.max(0, Math.min(1, (targetCam - idx + 0.5)));
      fill.style.transform = idx === stageIdx ? `scaleY(${Math.max(0.18, local)})` : 'scaleY(0)';
    });
  }

  function renderQrSvg() {
    const svg = document.getElementById('qrSvg');
    if (!svg) return;
    const cells = [];
    function finder(ox, oy) {
      for (let y = 0; y < 7; y++) for (let x = 0; x < 7; x++) {
        if (x === 0 || x === 6 || y === 0 || y === 6 || (x >= 2 && x <= 4 && y >= 2 && y <= 4)) {
          cells.push(`<rect x="${ox + x}" y="${oy + y}" width="1" height="1" fill="#062819"/>`);
        }
      }
    }
    finder(0, 0); finder(18, 0); finder(0, 18);
    for (let y = 0; y < 25; y++) for (let x = 0; x < 25; x++) {
      if ((x < 8 && y < 8) || (x > 16 && y < 8) || (x < 8 && y > 16)) continue;
      if (((x * 37 + y * 91 + 17) % 11) < 5) cells.push(`<rect x="${x}" y="${y}" width="1" height="1" fill="#062819"/>`);
    }
    svg.innerHTML = cells.join('');
  }

  async function hydrateGitHubRelease() {
    try {
      const r = await fetch(RELEASE_API, { headers: { Accept: 'application/vnd.github+json' } });
      if (!r.ok) return;
      const rel = await r.json();
      const assets = Array.isArray(rel.assets) ? rel.assets : [];
      const apk = assets.find(a => /universal/i.test(a.name) && /\.apk$/i.test(a.name))
        || assets.find(a => /\.apk$/i.test(a.name) && !/arm64|armv7|x86/i.test(a.name))
        || assets.find(a => /\.apk$/i.test(a.name));
      const url = apk?.browser_download_url || rel.html_url || RELEASE_FALLBACK;
      document.querySelectorAll('[data-download]').forEach(a => { a.href = url; });
      const ver = document.getElementById('releaseVersionText');
      if (ver && rel.tag_name) ver.textContent = rel.tag_name;
      const fn = document.getElementById('apkFileLabel');
      if (fn && apk?.name) fn.textContent = apk.name;
      const sz = document.getElementById('apkSizeLabel');
      if (sz && apk?.size) sz.textContent = `${(apk.size / 1024 / 1024).toFixed(1)} MB`;
      const dt = document.getElementById('releaseDateText');
      if (dt && rel.published_at) dt.textContent = new Date(rel.published_at).toLocaleDateString();
      const notes = document.getElementById('liveReleaseNotes');
      if (notes && rel.body) notes.textContent = rel.body.slice(0, 1200);
    } catch (_) {}
  }

  // Initialization on DOM Ready
  applyWorldBodyClass(selectedWorld);

  const rail = document.getElementById('chapterRail');
  if (rail) {
    const labels = ['Listen', 'Relaunch', '7 Worlds', 'Radar & EQ', 'Customize', 'Open Source', 'Download'];
    rail.innerHTML = labels.map((l, i) => `
      <button type="button" class="rail-item ${i === 0 ? 'is-active' : ''}" data-rail="${i}" onclick="scrollToStage(${i})" aria-label="Jump to ${l}">
        <span class="rail-label">${l}</span>
        <span class="rail-dot"><span class="rail-fill" id="railFill-${i}"></span></span>
      </button>
    `).join('');
  }

  const pillsWrap = document.getElementById('worldPills');
  if (pillsWrap) {
    pillsWrap.innerHTML = Object.entries(WORLDS).map(([id, w]) => `
      <button type="button" class="world-pill ${id === selectedWorld ? 'is-selected' : ''}" data-world="${id}" onclick="selectWorld('${id}')">
        <span class="world-dot" style="background:${w.accent}"></span>
        <span>${w.fullName}</span>
      </button>
    `).join('');
    const wd = document.getElementById('worldDesc');
    if (wd) wd.textContent = WORLDS[selectedWorld].desc;
  }

  const benchGrid = document.getElementById('benchIconsGrid');
  if (benchGrid) {
    benchGrid.innerHTML = Object.entries(WORLDS).map(([id, w]) => `
      <button type="button" class="icon-tile ${id === selectedIcon ? 'is-active' : ''}" data-icon="${id}" onclick="selectBenchIcon('${id}')">
        <canvas id="benchIcon-${id}" width="96" height="96"></canvas>
        <span>${w.name}</span>
      </button>
    `).join('');
    updateIconPairingLabel();
  }

  const faqSearch = document.getElementById('faqSearch');
  faqSearch?.addEventListener('input', () => {
    const q = faqSearch.value.trim().toLowerCase();
    document.querySelectorAll('.faq-item').forEach(el => {
      el.hidden = !!q && !el.textContent.toLowerCase().includes(q);
    });
  });

  document.getElementById('endPhoneCanvas')?.addEventListener('click', () => {
    phonePlaying = !phonePlaying;
    drawEndPhone();
  });

  renderQrSvg();
  updateCountdown();
  setInterval(updateCountdown, 1000);
  hydrateGitHubRelease();

  if (document.getElementById('scrollTrack')) {
    window.addEventListener('scroll', updateScrollStage, { passive: true });
    window.addEventListener('resize', () => { updateScrollStage(); drawEndPhone(); });
    updateScrollStage();
  }

  function loop() {
    animTick++;
    if (document.getElementById('landscapeCanvas')) renderLandscape();
    if (currentStage === 3 && document.getElementById('radarOrbCanvas')) drawRadarOrb();
    if (phonePlaying && currentStage === 6 && document.getElementById('endPhoneCanvas')) {
      phoneProg = (phoneProg + 0.0007) % 1;
      drawEndPhone();
    }
    requestAnimationFrame(loop);
  }
  requestAnimationFrame(loop);
})();
