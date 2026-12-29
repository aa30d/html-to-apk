export interface Page {
  id: string;
  title: string;
  description: string;
  path: string;
  folder: string;
  network: boolean;
  cors: boolean;
  color: string;
  symbol: string;
  html?: string;
  native?: boolean;
}
export interface BuildOptions {
  pageId: string;
  name: string;
  packageName: string;
  versionName: string;
  versionCode: number;
  network: boolean;
  fullscreen: boolean;
  icon?: string;
}
export function metadata(html: string, filename: string) {
  const doc = new DOMParser().parseFromString(html, "text/html");
  return {
    title:
      doc.querySelector("title")?.textContent?.trim() ||
      filename.replace(/\.html?$/i, ""),
    description:
      doc
        .querySelector('meta[name="description" i]')
        ?.getAttribute("content")
        ?.trim() || "",
  };
}
export function validateBuild(b: BuildOptions): string | null {
  if (!b.pageId) return "Choose an HTML page first.";
  if (!b.name.trim() || b.name.length > 60)
    return "Use an app name between 1 and 60 characters.";
  if (!/^[a-z][a-z0-9_]*(\.[a-z][a-z0-9_]*)+$/.test(b.packageName))
    return "Use a package name like com.example.myapp (lowercase letters, numbers, underscores).";
  if (!b.versionName.trim() || b.versionName.length > 40)
    return "Enter a version name (up to 40 characters).";
  if (
    !Number.isInteger(b.versionCode) ||
    b.versionCode < 1 ||
    b.versionCode > 2100000000
  )
    return "Version code must be a positive integer, at most 2100000000.";
  return null;
}
export const palettes = ["sage", "peach", "lavender", "blue", "yellow", "pink"];
export function escapeHtml(value: string): string {
  return value.replace(
    /[&<>"']/g,
    (c) =>
      ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" })[
        c
      ]!,
  );
}
export function applyPolicy(
  page: Page,
  key: "network" | "cors",
  enabled: boolean,
): Page {
  if (key === "cors")
    return { ...page, cors: enabled, network: enabled || page.network };
  return { ...page, network: enabled, cors: enabled && page.cors };
}
