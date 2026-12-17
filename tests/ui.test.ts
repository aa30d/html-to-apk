// @vitest-environment jsdom
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
async function boot() {
  await import("../src/main");
  await Promise.resolve();
}
function click(selector: string) {
  const el = document.querySelector<HTMLButtonElement>(selector);
  expect(el).toBeTruthy();
  el!.click();
}
beforeEach(() => {
  vi.resetModules();
  localStorage.clear();
  document.documentElement.dir = "ltr";
  document.body.innerHTML = '<div id="app"></div>';
  window.Folio = undefined;
  vi.spyOn(document, "addEventListener");
  vi.spyOn(window, "scrollTo").mockImplementation(() => {});
});
afterEach(() => {
  for (const [type, listener, options] of vi.mocked(document.addEventListener)
    .mock.calls)
    document.removeEventListener(type, listener, options);
  vi.restoreAllMocks();
});
describe("library workspace", () => {
  it("shows clearly marked browser examples as metadata cards", async () => {
    await boot();
    expect(document.querySelectorAll(".page-card")).toHaveLength(6);
    expect(document.querySelector(".device-pill")?.textContent).toContain(
      "Browser preview",
    );
    expect(document.querySelector(".page-card h3")?.textContent).toBe(
      "Welcome",
    );
  });
  it("filters pages by connection permission and search", async () => {
    await boot();
    click('[data-filter="connected"]');
    expect(document.querySelectorAll(".page-card")).toHaveLength(1);
    click('[data-filter="all"]');
    const search = document.querySelector<HTMLInputElement>("#search")!;
    search.value = "weather";
    search.dispatchEvent(new Event("input"));
    expect(document.querySelectorAll(".page-card")).toHaveLength(1);
    search.value = "not-a-real-title";
    search.dispatchEvent(new Event("input"));
    expect(document.querySelector(".empty-state")).toBeTruthy();
  });
  it("browses folder collections", async () => {
    await boot();
    click('[data-action="folders"]');
    expect(document.querySelectorAll(".folder-card")).toHaveLength(3);
    click('[data-folder="Personal"]');
    expect(document.querySelectorAll(".page-card")).toHaveLength(2);
  });
  it("persists per-page policy and prevents CORS without network", async () => {
    await boot();
    click('[data-permissions="demo-0"]');
    click("#page-cors");
    expect(
      document.querySelector<HTMLInputElement>("#page-network")!.checked,
    ).toBe(true);
    click("#page-network");
    expect(
      document.querySelector<HTMLInputElement>("#page-cors")!.checked,
    ).toBe(false);
    click("#page-network");
    click('[data-save-page="demo-0"]');
    await Promise.resolve();
    expect(JSON.parse(localStorage.getItem("folio-pages")!)[0]).toMatchObject({
      network: true,
      cors: false,
    });
  });
  it("renders the builder and updates its live preview", async () => {
    await boot();
    click('[data-view="builder"]');
    const field = document.querySelector<HTMLInputElement>("#build-name")!;
    field.value = "My tiny world";
    field.dispatchEvent(new Event("input"));
    expect(document.querySelector("#live-name")!.textContent).toBe(
      "My tiny world",
    );
    expect(document.querySelector(".private-note")!.textContent).toContain(
      "Android app",
    );
    const fullscreen =
      document.querySelector<HTMLInputElement>("#build-fullscreen")!;
    expect(fullscreen).toBeTruthy();
    fullscreen.checked = true;
    fullscreen.dispatchEvent(new Event("change"));
  });
  it("switches to Persian with RTL and back to English", async () => {
    await boot();
    click('[data-action="language"]');
    expect(document.documentElement.dir).toBe("rtl");
    expect(document.documentElement.lang).toBe("fa");
    expect(document.querySelector("h1")!.textContent).toContain("کتابخانه");
    click('[data-action="language"]');
    expect(document.documentElement.dir).toBe("ltr");
  });
  it("never pretends to build an APK in the browser", async () => {
    await boot();
    click('[data-permissions="demo-0"]');
    click('[data-build-page="demo-0"]');
    click('[data-action="build"]');
    await Promise.resolve();
    expect(document.querySelector(".toast")!.textContent).toContain(
      "Android app",
    );
  });
});
