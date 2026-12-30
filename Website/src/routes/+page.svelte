<script lang="ts">
  import Hero from '#lib/components/Hero.svelte';
  import Features from '#lib/components/Features.svelte';
  import Screenshots from '#lib/components/Screenshots.svelte';
  import Reviews from '#lib/components/Reviews.svelte';
  import FAQ from '#lib/components/FAQ.svelte';
  import Footer from '#lib/components/Footer.svelte';
  import PageMetadata from '#lib/components/PageMetadata.svelte';
  import { faqSchemaMainEntity } from '#lib/content/faqs.ts';
  const title = "VYBE — Your music, your way.";
  const description = "VYBE is a modern open-source Android music player for YouTube Music discovery, local playback, synced lyrics, offline downloads and personalized sound.";
  const url = "https://vybetune.vercel.app/";
  const softwareAppSchema = {"@context":"https://schema.org","@type":"SoftwareApplication",name:"VYBE",description,url,applicationCategory:"MultimediaApplication",operatingSystem:"Android 8.0+",offers:{"@type":"Offer",price:"0",priceCurrency:"USD"}};
  const faqSchema = {"@context":"https://schema.org","@type":"FAQPage",mainEntity:faqSchemaMainEntity};
</script>
<PageMetadata {title} {description} {url} />
<svelte:head>
  {@html `<script type="application/ld+json">${JSON.stringify(softwareAppSchema)}</script>`}
  {@html `<script type="application/ld+json">${JSON.stringify(faqSchema)}</script>`}
</svelte:head>
<main><Hero /><Features /><Screenshots /><Reviews /><FAQ /></main>
<Footer />
