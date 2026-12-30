import adapter from "@sveltejs/adapter-static";
import { enhancedImages } from "@sveltejs/enhanced-img";
import { sveltekit } from "@sveltejs/kit/vite";
import Icons from "unplugin-icons/vite";
import { defineConfig } from "vite";

export default defineConfig({
	plugins: [
		enhancedImages(),
		sveltekit({
			adapter: adapter()
		}),
		Icons({ compiler: "svelte" })
	],
	preview: { allowedHosts: ["*"] }
});

