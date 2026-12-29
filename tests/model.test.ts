// @vitest-environment jsdom
import { describe, it, expect } from "vitest";
import {
  metadata,
  validateBuild,
  escapeHtml,
  applyPolicy,
  type BuildOptions,
  type Page,
} from "../src/model";
const valid: BuildOptions = {
  pageId: "a",
  name: "My app",
  packageName: "com.example.my_app",
  versionName: "1.0",
  versionCode: 1,
  network: false,
  fullscreen: false,
};
describe("HTML metadata", () => {
  it("reads title and description rather than file metadata", () => {
    expect(
      metadata(
        '<title>  روز آرام  </title><meta NAME="Description" content="یک صفحهٔ کوچک">',
        "index.html",
      ),
    ).toEqual({ title: "روز آرام", description: "یک صفحهٔ کوچک" });
  });
  it("decodes entities and uses a filename fallback", () => {
    expect(metadata("<title>Tea &amp; ideas</title>", "index.html").title).toBe(
      "Tea & ideas",
    );
    expect(metadata("<h1>Hello</h1>", "notebook.htm")).toEqual({
      title: "notebook",
      description: "",
    });
  });
  it("escapes untrusted metadata for UI rendering", () => {
    expect(escapeHtml('<img src=x onerror="bad()"> & \'')).toBe(
      "&lt;img src=x onerror=&quot;bad()&quot;&gt; &amp; &#39;",
    );
  });
});
describe("build validation", () => {
  it("accepts a valid app", () => expect(validateBuild(valid)).toBeNull());
  it.each([
    "example",
    "Com.example.app",
    "com.1app",
    "com.example.bad-name",
    "com.example.<script>",
    "com..app",
    "com.example.",
  ])("rejects malformed package %s", (packageName) =>
    expect(validateBuild({ ...valid, packageName })).not.toBeNull(),
  );
  it.each([0, -1, 1.5, NaN, 2_100_000_001])(
    "rejects version code %s",
    (versionCode) =>
      expect(validateBuild({ ...valid, versionCode })).not.toBeNull(),
  );
  it("requires a source, name, and version", () => {
    for (const key of ["pageId", "name", "versionName"] as const)
      expect(validateBuild({ ...valid, [key]: "" })).not.toBeNull();
  });
});
describe("permission invariants", () => {
  const page = { network: false, cors: false } as Page;
  it("enabling CORS also enables networking", () =>
    expect(applyPolicy(page, "cors", true)).toMatchObject({
      network: true,
      cors: true,
    }));
  it("disabling networking also disables CORS", () =>
    expect(
      applyPolicy({ ...page, network: true, cors: true }, "network", false),
    ).toMatchObject({ network: false, cors: false }));
  it("does not mutate a page or enable CORS implicitly", () => {
    expect(applyPolicy(page, "network", true)).toMatchObject({
      network: true,
      cors: false,
    });
    expect(page).toMatchObject({ network: false, cors: false });
  });
});
