async function loadApkDownload() {
  const downloads = document.querySelectorAll("[data-apk-download]");
  const status = document.querySelector("#apk-status");
  const repo = "rsp777/ExpenseTracker";
  const response = await fetch("https://api.github.com/repos/" + repo + "/releases/latest");
  if (!response.ok) return;

  const release = await response.json();
  const tag = release?.tag_name;
  if (typeof tag !== "string" || !/^v\d+\.\d+\.\d+$/.test(tag) || !Array.isArray(release.assets)) return;

  const name = "ExpenseTracker-" + tag + ".apk";
  const url = "https://github.com/" + repo + "/releases/download/" + tag + "/" + name;
  const apk = release.assets.find((asset) => asset?.name === name &&
    asset.state === "uploaded" && asset.size > 0 && asset.browser_download_url === url);

  if (!apk) {
    status.textContent = "APK publication is pending for " + tag + ". See the source build steps below.";
    return;
  }

  for (const download of downloads) {
    download.href = url;
    download.textContent = "Download APK (" + tag + ")";
    download.hidden = false;
  }
  status.textContent = "Android package from the latest GitHub release.";
}

loadApkDownload().catch(() => {
  // Keep the release link available if GitHub cannot be reached.
});
