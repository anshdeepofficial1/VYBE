export const REPO = "https://github.com/anshdeepofficial1/VYBE";
export const RELEASES = REPO + "/releases";
export const LATEST = RELEASES + "/latest";
export const FALLBACK_APK = RELEASES + "/download/v2.0.2/VYBE-2.0.2-githubRelease.apk";
export const OBTAINIUM = "obtainium://add/" + REPO;
export const ANDROID_PACKAGE = "com.vybe.musicplayer";
export async function getLatestRelease(fetcher: typeof fetch = fetch) {
  const res = await fetcher("https://api.github.com/repos/anshdeepofficial1/VYBE/releases/latest", {headers: {"Accept": "application/vnd.github+json"}});
  if (!res.ok) throw new Error("Release temporarily unavailable");
  const release = await res.json();
  const apk = release.assets?.find((a: {name: string}) => /githubRelease\.apk$/i.test(a.name)) ?? release.assets?.find((a: {name: string}) => /\.apk$/i.test(a.name));
  const download = typeof apk?.browser_download_url === "string" && apk.browser_download_url.startsWith(RELEASES + "/download/") ? apk.browser_download_url : LATEST;
  return {download, version: release.tag_name, name: apk?.name, size: apk?.size, notes: release.body, published: release.published_at};
}
