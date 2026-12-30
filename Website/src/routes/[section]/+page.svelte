<script lang="ts">
  import { onMount } from 'svelte';
  import type { PageData } from './$types';
  import pages from '#lib/content/pages.json';
  import Logo from '#lib/components/Logo.svelte';
  import DownloadButtons from '#lib/components/DownloadButtons.svelte';
  import FAQ from '#lib/components/FAQ.svelte';
  import Features from '#lib/components/Features.svelte';
  import Footer from '#lib/components/Footer.svelte';
  import PageMetadata from '#lib/components/PageMetadata.svelte';
  import { getLatestRelease, LATEST } from '#lib/content/downloads.ts';
  let {data}: {data:PageData} = $props();
  const basic = $derived(pages[data.section as keyof typeof pages]);
  const titles:Record<string,string> = {download:'Get the latest VYBE',help:'Common questions',changelog:'Release history',countdown:'A new VYBE is here',play:'Open this song in VYBE',404:'Page not found'};
  const heading = $derived(basic?.title ?? titles[data.section] ?? 'Page not found');
  let release = $state<Awaited<ReturnType<typeof getLatestRelease>> | null>(null);
  onMount(() => {
    if (data.section === 'download' || data.section === 'changelog') getLatestRelease().then(v => release=v).catch(() => {});
  });
</script>
<PageMetadata title={heading + ' — VYBE'} description={basic?.lead ?? 'Official VYBE Android music player'} url={'https://vybetune.vercel.app/' + data.section} noindex={data.section === '404' || data.section === 'play'} />
<main class="article">
  <a href="/" class="back-link"><span class="back-logo"><Logo /></span> Back to VYBE</a>
  <h1>{heading}</h1>
  {#if basic}
    <p class="intro">{basic.lead}</p>
    {#if data.section === 'features'}<Features />{:else}
      <div class="prose">{#each basic.cards as card}<section>{@html card}</section>{/each}</div>
    {/if}
  {:else if data.section === 'download'}
    <p class="intro">Install the latest official signed Android APK from GitHub Releases.</p>
    <DownloadButtons />
    <div class="prose">
      <section><h2>Latest version</h2><p>{release?.version ?? 'v2.0.2'} · {release?.name ?? 'VYBE-2.0.2-githubRelease.apk'} · {release?.size ? (release.size / 1048576).toFixed(2) : '33.31'} MB</p><p><a href={LATEST}>View official release and checksums</a></p></section>
      <section><h2>Android requirements</h2><p>Android 8.0 and newer. Open the downloaded APK and grant installation permission to your selected browser or file manager if prompted.</p></section>
      <section><h2>Upgrading from 0.14.x?</h2><p>Back up your data first. VYBE 2.0 requires a fresh installation from 0.14.x or older; old local data will not migrate. Updating from one 2.0.x release to another works without uninstalling.</p></section>
    </div>
  {:else if data.section === 'help'}
    <FAQ />
  {:else if data.section === 'changelog'}
    <p class="intro">Read what's new in the latest official Android build.</p>
    <div class="prose"><section><h2>{release?.version ?? 'VYBE 2.0.2'}</h2>
      <p class="release-notes">{release?.notes ?? 'Live lyrics redesign, more accurate lyrics timing, optional AI Lab, and player polish.'}</p>
      <p><a href="https://github.com/anshdeepofficial1/VYBE/releases">All releases on GitHub</a></p>
    </section></div>
  {:else if data.section === 'countdown'}
    <p class="intro">VYBE 2.0 is available now. The redesigned Android music experience is ready to download.</p><DownloadButtons />
  {:else if data.section === 'play'}
    <p class="intro">Install VYBE and reopen the shared link to play music in the Android app.</p><DownloadButtons />
  {:else}
    <p class="intro">The page you requested could not be found.</p><a class="btn-pill" href="/">Go home</a>
  {/if}
</main>
<Footer />
<style>
  .article {width:min(100%,48rem); margin-inline:auto;padding:clamp(2rem,7vw,6rem) var(--page-gutter) clamp(4rem,9vw,8rem)}
  .back-link{display:inline-flex;min-height:2.75rem;align-items:center;gap:.625rem;margin-bottom:clamp(3rem,8vw,6rem);border-radius:var(--radius-full);padding-inline:.875rem;color:var(--color-text-muted);background:var(--color-surface);font-size:.8125rem;font-weight:700}
  .back-link:hover{color:var(--color-text);background:var(--color-surface-highest)}
  .back-logo :global(img){width:1.375rem;height:1.375rem}
  h1{font-family:var(--font-display);font-size:clamp(2.75rem,9vw,5rem);font-weight:700;letter-spacing:-.05em;line-height:1}
  .intro{margin:1.5rem 0 2.5rem;color:var(--color-text-muted);font-size:1.125rem;line-height:1.65}
  .prose{color:var(--color-text-muted);font-size:1rem;line-height:1.8;margin-top:2.5rem}
  .prose > section + section {margin-top:2.5rem}
  .prose :global(h2), .prose :global(h3){margin-bottom:.875rem;color:var(--color-text);font-family:var(--font-display);font-size:clamp(1.5rem,4vw,2rem);font-weight:700;letter-spacing:-.025em;line-height:1.2}
  .prose :global(p+p){margin-top:1.125rem}
  .prose :global(a){color:var(--color-text);text-decoration:underline;text-underline-offset:.2em}
  .release-notes{white-space:pre-wrap}
</style>
