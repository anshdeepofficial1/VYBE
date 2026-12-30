<script lang="ts">
  import AndroidIcon from "~icons/simple-icons/android";
  import GithubIcon from "~icons/simple-icons/github";
  import ArrowDownTrayIcon from "~icons/heroicons/arrow-down-tray-solid";
  import ArrowPathIcon from "~icons/heroicons/arrow-path-solid";
  import { onMount } from "svelte";
  import { FALLBACK_APK, RELEASES, REPO, OBTAINIUM, getLatestRelease } from "#lib/content/downloads.ts";
  let download = $state(FALLBACK_APK);
  onMount(() => { getLatestRelease().then(r => download = r.download).catch(() => {}); });
</script>
<div class="download-buttons">
  <div class="store-buttons">
    <a href={download} class="store-button"><AndroidIcon /> Download APK</a>
    <a href={RELEASES} target="_blank" rel="noopener noreferrer" class="store-button"><GithubIcon /> GitHub Releases</a>
  </div>
  <div class="desktop-buttons">
    <a href={OBTAINIUM} class="desktop-button"><ArrowDownTrayIcon /> Obtainium</a>
    <a href="/download" class="desktop-button"><ArrowPathIcon /> Installation guide</a>
    <a href={REPO} class="desktop-button"><GithubIcon /> Source code</a>
  </div>
</div>
<style>
  .download-buttons {
    display: flex;
    flex-direction: column;
    gap: 0.75rem;
  }

  .store-buttons,
  .desktop-buttons {
    display: flex;
    flex-wrap: wrap;
    gap: 0.5rem;
  }

  .store-button,
  .desktop-button {
    display: inline-flex;
    min-height: 2.875rem;
    align-items: center;
    justify-content: center;
    gap: 0.625rem;
    border-radius: var(--radius-pill);
    padding-inline: 1rem;
    font-size: 0.8125rem;
    font-weight: 700;
    line-height: 1;
    transition:
      border-radius var(--motion-expressive) var(--ease-standard),
      color var(--motion-fast) var(--ease-standard),
      background-color var(--motion-fast) var(--ease-standard);
  }

  .store-button {
    color: var(--color-on-primary);
    background: var(--color-text);
  }

  .store-button:hover,
  .store-button:focus-visible {
    border-radius: var(--radius-md);
    background: #fff;
  }

  .store-button :global(svg) {
    width: 1.125rem;
    height: 1.125rem;
  }

  .desktop-button {
    color: var(--color-text-muted);
    background: var(--color-surface-highest);
  }

  .desktop-button:hover,
  .desktop-button:focus-visible {
    color: var(--color-text);
    background: var(--color-surface-hover);
  }

  .desktop-button:hover,
  .desktop-button:focus-visible {
    border-radius: var(--radius-md);
  }

  .desktop-button :global(svg) {
    width: 0.9375rem;
    height: 0.9375rem;
  }

  @media (max-width: 460px) {
    .store-button,
    .desktop-button {
      flex: 1 1 auto;
    }
  }
</style>

