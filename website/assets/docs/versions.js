// Managed version registry for JMQX documentation snapshots.
// Use scripts/docs/snapshot-version.sh <version> [git-ref] [--set-default] on new releases.
export const DEFAULT_VERSION = "v1.2";

export const DOCS_VERSIONS = [
  {
    id: "v1.2",
    label: { "en-US": "v1.2 (Latest)", "zh-CN": "v1.2（最新）" },
    shortLabel: "v1.2",
    basePath: "./docs/versions/v1.2",
    status: "latest",
    gitRef: "v1.2.0"
  },
  {
    id: "next",
    label: { "en-US": "next (master)", "zh-CN": "next（开发版）" },
    shortLabel: "next",
    basePath: "./docs",
    status: "next",
    gitRef: "master"
  },
  {
    id: "v1.1",
    label: { "en-US": "v1.1", "zh-CN": "v1.1" },
    shortLabel: "v1.1",
    basePath: "./docs/versions/v1.1",
    status: "archived",
    gitRef: "v1.1.0"
  },
  {
    id: "v1.0",
    label: { "en-US": "v1.0", "zh-CN": "v1.0" },
    shortLabel: "v1.0",
    basePath: "./docs/versions/v1.0",
    status: "archived",
    gitRef: "v1.0.0"
  }
];
