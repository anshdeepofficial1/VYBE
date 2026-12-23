<script lang="ts">
  import ScrollReveal from "./ScrollReveal.svelte";
  import SectionHeader from "./SectionHeader.svelte";
  import MusicIcon from "~icons/heroicons/musical-note-solid";
  import GithubIcon from "~icons/simple-icons/github";
  import SparklesIcon from "~icons/heroicons/sparkles-solid";
  import ChevronLeftIcon from "~icons/heroicons/chevron-left-solid";
  import ChevronRightIcon from "~icons/heroicons/chevron-right-solid";

  type Highlight = { text:string; name:string; source:string; icon: typeof MusicIcon };
  const featuredReviews: Highlight[] = [
    {text:"Live lyrics that flow with your music, right below the artwork.",name:"Live Lyrics Redesign",source:"VYBE 2.0.2",icon:MusicIcon},
    {text:"Smarter timing for regular tracks, slowed songs and remixes.",name:"Better Lyrics Timing",source:"VYBE 2.0.2",icon:MusicIcon},
    {text:"Read foreign-language lyrics in Hinglish, phonetic English or translation.",name:"Optional AI Lab",source:"VYBE 2.0.2",icon:SparklesIcon},
    {text:"A rebuilt Android experience powered by Material 3 Expressive.",name:"VYBE 2.0",source:"Open source",icon:GithubIcon}
  ];
  const supportingReviews: Highlight[] = [
    {text:"Discover music, playlists, mixes and charts without a mandatory account.",name:"Discovery",source:"VYBE",icon:MusicIcon},
    {text:"A unified music library for local files and offline downloads.",name:"Library",source:"VYBE",icon:MusicIcon},
    {text:"Shape your listening with Smart EQ and 10-band equalization.",name:"Audio",source:"VYBE",icon:MusicIcon},
    {text:"Optional AI Mood DJ, Song Vibe & Story and Smart EQ insights, using your own Gemini key.",name:"AI Lab",source:"VYBE",icon:SparklesIcon}
  ];

  let featuredIndex = $state(0);
  let carouselHovered = $state(false);
  let carouselFocused = $state(false);
  let prefersReducedMotion = $state(false);

  const featuredReview = $derived(featuredReviews[featuredIndex]!);
  const carouselPaused = $derived(carouselHovered || carouselFocused || prefersReducedMotion);

  function showReview(index: number) {
    featuredIndex = (index + featuredReviews.length) % featuredReviews.length;
  }

  function previousReview() {
    showReview(featuredIndex - 1);
  }

  function nextReview() {
    showReview(featuredIndex + 1);
  }

  function handleCarouselFocusOut(event: FocusEvent) {
    const currentTarget = event.currentTarget;
    carouselFocused =
      currentTarget instanceof HTMLElement &&
      event.relatedTarget instanceof Node &&
      currentTarget.contains(event.relatedTarget);
  }

  $effect(() => {
    const media = window.matchMedia("(prefers-reduced-motion: reduce)");
    const updatePreference = () => {
      prefersReducedMotion = media.matches;
    };

    updatePreference();
    media.addEventListener("change", updatePreference);
    return () => media.removeEventListener("change", updatePreference);
  });

  $effect(() => {
    const currentIndex = featuredIndex;
    if (carouselPaused) return;

    const timeout = window.setTimeout(() => {
      showReview(currentIndex + 1);
    }, 8000);

    return () => window.clearTimeout(timeout);
  });
</script>

<section id="whats-new" class="bleed-section">
  <div class="reviews-header">
    <SectionHeader
      label="Updates"
      heading="Always getting better"
      description="Explore the latest additions to the VYBE experience."
      descriptionGap="0"
    />
  </div>

  <div class="featured-wrap">
    <ScrollReveal>
      <article
        class="featured-review"
        aria-label="Featured release highlights"
        aria-roledescription="carousel"
        onpointerenter={() => carouselHovered = true}
        onpointerleave={() => carouselHovered = false}
        onfocusin={() => carouselFocused = true}
        onfocusout={handleCarouselFocusOut}
      >
        <div class="featured-top">
          <div class="upvote">Latest updates</div>

          <div class="carousel-controls">
            <button type="button" class="carousel-arrow" onclick={previousReview} aria-label="Previous featured highlight">
              <ChevronLeftIcon />
            </button>
            <div class="carousel-dots" role="group" aria-label="Choose featured highlight">
              {#each featuredReviews as _, index}
                <button
                  type="button"
                  class="carousel-dot"
                  class:active={featuredIndex === index}
                  onclick={() => showReview(index)}
                  aria-label={`Show featured highlight ${index + 1}`}
                  aria-current={featuredIndex === index ? "true" : undefined}
                ></button>
              {/each}
            </div>
            <button type="button" class="carousel-arrow" onclick={nextReview} aria-label="Next featured highlight">
              <ChevronRightIcon />
            </button>
          </div>
        </div>

        <div class="featured-slide" aria-live={carouselPaused ? "polite" : "off"}>
          {#key featuredIndex}
            {@const FeaturedSourceIcon = featuredReview.icon}
            <div class="featured-content">
              <p class="feature-headline">{featuredReview.text}</p>
              <div class="review-footer">
                <span class="review-name">{featuredReview.name}</span>
                <div class="review-source">
                  <FeaturedSourceIcon />
                  <span>{featuredReview.source}</span>
                </div>
              </div>
            </div>
          {/key}
        </div>
      </article>
    </ScrollReveal>
  </div>

  <div class="review-strip content-pad" role="list" aria-label="More VYBE features">
    {#each supportingReviews as review}
      {@const SourceIcon = review.icon}
      <article class="review-card" role="listitem">
        <div class="upvote">Feature</div>
        <p class="review-text">{review.text}</p>
        <div class="review-footer">
          <span class="review-name">{review.name}</span>
          <div class="review-source">
            <SourceIcon />
            <span>{review.source}</span>
          </div>
        </div>
      </article>
    {/each}
  </div>
</section>

<style>
  .reviews-header,
  .featured-wrap {
    width: min(100%, var(--page-width));
    margin-inline: auto;
    padding-inline: var(--page-gutter);
  }

  .reviews-header {
    margin-bottom: clamp(2rem, 5vw, 3.5rem);
  }

  .featured-review {
    display: flex;
    min-height: clamp(22rem, 42vw, 31rem);
    flex-direction: column;
    justify-content: space-between;
    border-radius: var(--radius-xl);
    padding: clamp(1.5rem, 6vw, 4rem);
    background: var(--color-surface);
  }

  .featured-top {
    display: flex;
    align-items: center;
    justify-content: space-between;
    gap: 1rem;
  }

  .featured-top .upvote {
    margin-bottom: 0;
  }

  .carousel-controls,
  .carousel-dots {
    display: flex;
    align-items: center;
  }

  .carousel-controls {
    gap: 0.375rem;
  }

  .carousel-dots {
    gap: 0.375rem;
    padding-inline: 0.25rem;
  }

  .carousel-arrow,
  .carousel-dot {
    display: flex;
    align-items: center;
    justify-content: center;
    border-radius: var(--radius-full);
    color: var(--color-text-muted);
    background: var(--color-surface-highest);
    transition:
      color var(--motion-fast) var(--ease-standard),
      background-color var(--motion-fast) var(--ease-standard);
  }

  .carousel-arrow {
    width: 2.25rem;
    height: 2.25rem;
  }

  .carousel-arrow :global(svg) {
    width: 1rem;
    height: 1rem;
  }

  .carousel-dot {
    width: 0.5rem;
    height: 0.5rem;
    padding: 0;
    background: var(--color-text-subtle);
  }

  .carousel-dot.active {
    background: var(--color-text);
  }

  .carousel-arrow:hover,
  .carousel-arrow:focus-visible,
  .carousel-dot:hover,
  .carousel-dot:focus-visible {
    color: var(--color-text);
    background: rgb(237 237 237 / 0.18);
  }

  .carousel-dot:focus-visible {
    box-shadow: 0 0 0 0.25rem rgb(237 237 237 / 0.12);
  }

  .featured-slide {
    display: grid;
    flex: 1;
  }

  .featured-content {
    display: flex;
    flex-direction: column;
    justify-content: space-between;
    animation: featured-review-enter var(--motion-normal) var(--ease-standard) both;
  }

  @keyframes featured-review-enter {
    from {
      opacity: 0;
      transform: translateY(0.5rem);
    }

    to {
      opacity: 1;
      transform: translateY(0);
    }
  }

  .featured-review .feature-headline {
    max-width: 24ch;
    margin: 2rem 0;
    font-family: var(--font-display);
    font-size: clamp(1.75rem, 4.5vw, 3.25rem);
    font-weight: 700;
    letter-spacing: -0.035em;
    line-height: 1.15;
  }

  .review-strip {
    display: flex;
    gap: 1rem;
    margin-top: 1rem;
    overflow-x: auto;
    scroll-snap-type: x mandatory;
    scrollbar-width: none;
  }

  .review-strip::-webkit-scrollbar {
    display: none;
  }

  .review-card {
    display: flex;
    width: min(82vw, 20rem);
    min-height: 14rem;
    flex-shrink: 0;
    flex-direction: column;
    border-radius: var(--radius-lg);
    padding: 1.5rem;
    background: var(--color-surface-high);
    scroll-snap-align: start;
  }

  .review-card:nth-child(3n) {
    background: var(--color-surface);
  }

  .upvote,
  .review-footer,
  .review-source {
    display: flex;
    align-items: center;
  }

  .upvote {
    width: fit-content;
    gap: 0.375rem;
    margin-bottom: 1.25rem;
    border-radius: var(--radius-full);
    padding: 0.375rem 0.625rem;
    color: #ff9a7d;
    background: rgb(255 118 82 / 0.14);
    font-size: 0.75rem;
    font-weight: 800;
  }

  .upvote :global(svg) {
    width: 0.875rem;
    height: 0.875rem;
  }

  .review-source :global(svg) {
    width: 0.875rem;
    height: 0.875rem;
  }

  .review-text {
    flex: 1;
    margin-bottom: 1.5rem;
    color: var(--color-text-muted);
    font-size: 0.9375rem;
    line-height: 1.65;
  }

  .review-footer {
    justify-content: space-between;
    gap: 1rem;
  }

  .review-name {
    font-size: 0.8125rem;
    font-weight: 700;
  }

  .review-source {
    flex-shrink: 0;
    gap: 0.375rem;
    color: var(--color-text-subtle);
    font-size: 0.6875rem;
    font-weight: 600;
  }

  .content-pad {
    padding-left: max(var(--page-gutter), calc((100vw - var(--page-width)) / 2 + var(--page-gutter)));
    padding-right: var(--page-gutter);
    scroll-padding-left: max(var(--page-gutter), calc((100vw - var(--page-width)) / 2 + var(--page-gutter)));
  }
</style>

