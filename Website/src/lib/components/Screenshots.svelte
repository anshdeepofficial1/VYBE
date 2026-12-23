<script lang="ts">
  import SectionHeader from './SectionHeader.svelte';
  import DevicePhoneIcon from '~icons/heroicons/device-phone-mobile-solid';
  import LibraryIcon from '~icons/heroicons/rectangle-stack-solid';
  import PlayIcon from '~icons/heroicons/play-solid';
  import LyricsIcon from '~icons/heroicons/chat-bubble-bottom-center-text-solid';
  import ChevronLeftIcon from '~icons/heroicons/chevron-left-solid';
  import ChevronRightIcon from '~icons/heroicons/chevron-right-solid';
  import home from '$lib/assets/screenshots/vybe-home.jpg?enhanced';
  import search from '$lib/assets/screenshots/vybe-search.jpg?enhanced';
  import library from '$lib/assets/screenshots/vybe-library.jpg?enhanced';
  import player from '$lib/assets/screenshots/vybe-player.jpg?enhanced';
  import lyrics from '$lib/assets/screenshots/vybe-lyrics.jpg?enhanced';
  import playlist from '$lib/assets/screenshots/vybe-playlist.jpg?enhanced';
  import queue from '$lib/assets/screenshots/vybe-queue.jpg?enhanced';
  type DeviceType = 'all' | 'discover' | 'library' | 'player';
  const sizes = '(min-width: 1024px) 245px, 206px';
  const shots = [
    {image: home, alt:'VYBE home'}, {image: search, alt:'VYBE search'},
    {image: library, alt:'VYBE library'}, {image: player, alt:'VYBE now playing'},
    {image: lyrics, alt:'VYBE synchronized lyrics'}, {image: playlist, alt:'VYBE playlist'},
    {image: queue, alt:'VYBE playback queue'}
  ];
  const devices = [
    {id:'all' as const, icon:DevicePhoneIcon, label:'All screens', sizes, shots},
    {id:'discover' as const, icon:LyricsIcon, label:'Discover', sizes, shots:[shots[0],shots[1]]},
    {id:'library' as const, icon:LibraryIcon, label:'Library', sizes, shots:[shots[2],shots[5],shots[6]]},
    {id:'player' as const, icon:PlayIcon, label:'Player', sizes, shots:[shots[3],shots[4],shots[6]]}
  ];
  let active: DeviceType = $state('all');
  let loaded: Record<DeviceType, boolean> = $state({all:true, discover:false, library:false, player:false});
  let scrollContainer: HTMLElement | undefined = $state();
  let canScrollLeft = $state(false);
  let canScrollRight = $state(false);
  let intendedScrollLeft: number | undefined;

  function selectDevice(device: DeviceType) {
    loaded[device] = true;
    active = device;
  }
  function updateScrollState() {
    if (!scrollContainer) return;
    if (intendedScrollLeft !== undefined && Math.abs(scrollContainer.scrollLeft - intendedScrollLeft) < 2) {
      intendedScrollLeft = undefined;
    }

    canScrollLeft = scrollContainer.scrollLeft > 10;
    canScrollRight = scrollContainer.scrollLeft < scrollContainer.scrollWidth - scrollContainer.clientWidth - 10;
  }

  function scroll(dir: 'left' | 'right') {
    if (!scrollContainer) return;

    const items = Array.from(scrollContainer.querySelectorAll<HTMLElement>('.screenshot-item'));
    const maxScroll = scrollContainer.scrollWidth - scrollContainer.clientWidth;

    if (!items.length || maxScroll <= 0) return;

    const tolerance = 2;
    const current = scrollContainer.scrollLeft;
    const base = intendedScrollLeft ?? current;
    const containerLeft = scrollContainer.getBoundingClientRect().left;
    const paddingLeft = parseFloat(getComputedStyle(scrollContainer).paddingLeft) || 0;
    const targets = items.map((item) => item.getBoundingClientRect().left - containerLeft + current - paddingLeft);
    const target = dir === 'right'
      ? Math.min(targets.find((left) => left > base + tolerance) ?? maxScroll, maxScroll)
      : targets.filter((left) => left < base - tolerance && left <= maxScroll + tolerance).at(-1) ?? 0;

    intendedScrollLeft = target;
    canScrollLeft = target > 10;
    canScrollRight = target < maxScroll - 10;
    scrollContainer.scrollTo({ left: target });
  }

  $effect(() => {
    // Re-check scroll state after the active tab changes.
    const currentActive = active;
    const el = document.getElementById(`screenshots-${currentActive}-panel`);

    intendedScrollLeft = undefined;
    scrollContainer = el ?? undefined;

    if (el) {
      // Double rAF waits for layout after the DOM update.
      const raf = requestAnimationFrame(() => {
        requestAnimationFrame(() => {
          if (currentActive === active && el === scrollContainer) updateScrollState();
        });
      });
      return () => cancelAnimationFrame(raf);
    } else {
      canScrollLeft = false;
      canScrollRight = false;
    }
  });
</script>

<section id="screenshots" class="bleed-section">
  <div class="screenshots-header">
    <SectionHeader
      label="Preview"
      heading="Designed with care"
      description="Explore the real VYBE Android experience."
      descriptionGap="2rem"
    >
      <div class="screenshot-controls">
        <div class="device-tabs" role="group" aria-label="Screenshot device">
          {#each devices as device}
            {@const DeviceIcon = device.icon}
            <button
              type="button"
              onclick={() => selectDevice(device.id)}
              aria-pressed={active === device.id}
              aria-controls={`screenshots-${device.id}-panel`}
              aria-label={`Show ${device.label} screenshots`}
              class="device-button"
              class:active={active === device.id}
            >
              <DeviceIcon />
              <span class="device-label">{device.label}</span>
            </button>
          {/each}
        </div>

        <div class="scroll-arrows">
          <button
            type="button"
            aria-label="Scroll screenshots left"
            onclick={() => scroll('left')}
            disabled={!canScrollLeft}
            class="scroll-arrow"
            class:enabled={canScrollLeft}
          >
            <ChevronLeftIcon />
          </button>
          <button
            type="button"
            aria-label="Scroll screenshots right"
            onclick={() => scroll('right')}
            disabled={!canScrollRight}
            class="scroll-arrow"
            class:enabled={canScrollRight}
          >
            <ChevronRightIcon />
          </button>
        </div>
      </div>
    </SectionHeader>
  </div>

  <div class="screenshot-panels">
    {#each devices as device (device.id)}
      <div
        id={`screenshots-${device.id}-panel`}
        role="region"
        aria-label={`${device.label} screenshots`}
        aria-hidden={active !== device.id}
        class="screenshot-strip scrollbar-hide content-pad"
        class:panel-active={active === device.id}
        onscroll={() => {
          if (active === device.id) updateScrollState();
        }}
      >
        {#if loaded[device.id]}
          {#each device.shots as shot}
            <div class="screenshot-item">
              <div class="screenshot-frame phone-frame">
                <enhanced:img
                  src={shot.image}
                  alt={shot.alt}
                  loading="lazy"
                  class="screenshot-image"
                  sizes={device.sizes}
                />
              </div>
            </div>
          {/each}
        {/if}
      </div>
    {/each}
  </div>
</section>

<style>
  .screenshots-header {
    max-width: 64rem;
    margin-inline: auto;
    margin-bottom: clamp(2rem, 5vw, 3.5rem);
    padding-inline: 1.5rem;
  }

  .screenshot-controls {
    display: flex;
    align-items: center;
    gap: 0.75rem;
  }

  .device-tabs {
    display: flex;
    width: fit-content;
    max-width: 100%;
    gap: var(--group-gap);
    overflow-x: auto;
    border-radius: var(--radius-full);
    padding: 0.25rem;
    background: var(--color-surface);
    scrollbar-width: none;
  }

  .device-tabs::-webkit-scrollbar {
    display: none;
  }

  .device-button {
    display: flex;
    min-height: 2.75rem;
    flex-shrink: 0;
    align-items: center;
    justify-content: center;
    gap: 0.5rem;
    border-radius: var(--radius-pill);
    padding-inline: 0.875rem;
    color: var(--color-text-muted);
    font-size: 0.8125rem;
    font-weight: 700;
    transition:
      border-radius var(--motion-expressive) var(--ease-standard),
      color var(--motion-fast) var(--ease-standard),
      background-color var(--motion-fast) var(--ease-standard);
  }

  .device-button:not(.active):hover,
  .device-button:not(.active):focus-visible {
    color: var(--color-text);
    background: rgb(237 237 237 / 0.12);
  }

  .device-button.active {
    color: var(--color-on-primary);
    background: var(--color-text);
  }

  .device-button.active:hover,
  .device-button.active:focus-visible {
    border-radius: var(--radius-md);
    background: #fff;
  }

  .device-button :global(svg),
  .scroll-arrow :global(svg) {
    width: 1.125rem;
    height: 1.125rem;
  }

  .device-label {
    display: none;
  }

  .scroll-arrows {
    display: none;
    align-items: center;
    gap: var(--group-gap);
    margin-left: auto;
  }

  .scroll-arrow {
    display: flex;
    width: 2.75rem;
    height: 2.75rem;
    align-items: center;
    justify-content: center;
    border-radius: var(--radius-pill);
    color: var(--color-text-subtle);
    background: var(--color-surface);
    transition:
      border-radius var(--motion-expressive) var(--ease-standard),
      color var(--motion-fast) var(--ease-standard),
      background-color var(--motion-fast) var(--ease-standard);
  }

  .scroll-arrow.enabled {
    color: var(--color-text);
  }

  .scroll-arrow.enabled:hover,
  .scroll-arrow.enabled:focus-visible {
    border-radius: var(--radius-md);
    background: var(--color-surface-highest);
  }

  .screenshot-panels {
    position: relative;
    min-height: calc(420px + 1rem);
  }

  .screenshot-strip {
    position: absolute;
    top: 0;
    left: 0;
    display: flex;
    width: 100%;
    gap: 1.25rem;
    overflow-x: auto;
    scroll-behavior: smooth;
    padding-bottom: 1rem;
    opacity: 0;
    pointer-events: none;
    scroll-snap-type: x mandatory;
    transition: opacity var(--motion-normal) var(--ease-standard);
  }

  .screenshot-strip.panel-active {
    position: relative;
    z-index: 1;
    opacity: 1;
    pointer-events: auto;
  }

  .screenshot-item {
    height: 420px;
    flex-shrink: 0;
    scroll-snap-align: start;
  }

  .screenshot-frame {
    height: 100%;
    overflow: hidden;
  }

  .phone-frame {
    border-radius: 2rem;
  }

  .screenshot-image {
    display: block;
    width: auto;
    height: 100%;
    object-fit: contain;
  }

  .content-pad {
    padding-left: max(1.5rem, calc((100vw - 64rem) / 2 + 1.5rem));
    padding-right: 1.5rem;
    scroll-padding-left: max(1.5rem, calc((100vw - 64rem) / 2 + 1.5rem));
  }

  .scrollbar-hide {
    -ms-overflow-style: none;
    scrollbar-width: none;
  }

  .scrollbar-hide::-webkit-scrollbar {
    display: none;
  }

  @media (min-width: 560px) {
    .device-label {
      display: inline;
    }
  }

  @media (min-width: 768px) {
    .scroll-arrows {
      display: flex;
    }
  }

  @media (min-width: 1024px) {
    .screenshot-panels {
      min-height: calc(500px + 1rem);
    }

    .screenshot-item {
      height: 500px;
    }
  }
</style>

