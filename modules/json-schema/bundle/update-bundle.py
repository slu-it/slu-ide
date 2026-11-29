#!/usr/bin/env python3
"""Builds the bundled JSON Schemas of the json-schema module (ADR 0200).

Run with isolated mode so that nothing in the current folder is imported:

    python3 -I modules/json-schema/bundle/update-bundle.py [--pins FILE] [--out DIR] [--work DIR]
    python3 -I modules/json-schema/bundle/update-bundle.py --update-pins      # moves every pinned commit to HEAD

What it does:
  1. reads the pins (`pins.txt`: one commit per repository, the Kubernetes version, the sha256 of the networknt jar);
  2. takes the SchemaStore catalog at its pinned commit and, for every catalog name in BUNDLE, fetches the schema
     (schemastore.org hosts are answered from the pinned repository files, GitHub raw and GitLab raw URLs are
     rewritten to the pinned commit, other https hosts are fetched as they are);
  3. computes the `$ref` closure of every schema and fetches that too, so that the bundle is closed: networknt fails a
     whole schema on one unresolvable ref. A schema whose closure cannot be fetched (blocked host, 404, an http ref
     that is not a bundled alias) is dropped and listed under "dropped" in the manifest;
  4. adds the JSON Schema meta-schemas from the networknt jar (sha256 checked) and the Kubernetes kinds of
     KUBERNETES (yannh/kubernetes-json-schema, `-standalone-strict`) as plain files;
  5. writes the files and `manifest.json` (every URI a file answers to, sha256, bytes, draft, catalog names and
     fileMatch globs, Kubernetes apiVersion and kind).

Every download uses `curl -L` over https only (also for redirects). Content is checked three ways: GitHub and GitLab
URLs are pinned to a commit, the manifest holds the sha256 of every file, and a file fetched again from the same
pinned URL must have the sha256 of the previous manifest, or the run stops. The network is used only here, at build
time by a maintainer, never by the app (ADR 0200).
"""

import argparse
import hashlib
import io
import json
import re
import subprocess
import sys
import zipfile
from pathlib import Path
from urllib.parse import quote, urldefrag, urljoin, urlsplit

HERE = Path(__file__).resolve().parent
DEFAULT_OUT = HERE.parent / "src/main/resources/dev/sluide/jsonschema/bundle"

# Catalog names (SchemaStore's catalog.json) of the schemas to bundle. The budget of the plain schemas is 15 MiB.
BUNDLE = [
    "package.json", "tsconfig.json", "jsconfig.json", ".eslintrc", "prettierrc.json", "babelrc.json", "lerna.json",
    "Turborepo", "Deno Config (deno.json)", "Biome Formatter Config",
    "GitHub Action", "GitHub Workflow", "GitHub Discussion", "GitHub Funding", "GitHub Issue Template configuration",
    "GitHub Issue Template forms", "GitHub Workflow Template Properties", "dependabot-v2.json",
    "GitHub automatically generated release notes configuration",
    "gitlab-ci", "bitbucket-pipelines", "CircleCI config.yml", "Azure Pipelines",
    "docker-compose.yml", "devcontainer.json", "Helm Chart.yaml", "Helm Chart.lock", "kustomization.yaml",
    "openapi.json", "Swagger API 2.0", "Renovate", "mkdocs.yml", ".pre-commit-config.yml", ".pre-commit-hooks.yml",
    "Serverless Framework Configuration", "pnpm Workspace (pnpm-workspace.yaml)", "Claude Code Settings",
    "commitlint (.commitlintrc)", "Stylelint (.stylelintrc)",
]

# Where a catalog URL's schema is read from when the catalog's host is not the best place (still https).
MIRRORS = {
    "https://turborepo.org/schema.json":
        "https://raw.githubusercontent.com/vercel/turborepo/main/packages/turbo-types/schemas/schema.json",
}

# Kubernetes kinds: (kind, group, version). The yannh file is <kind>-<group>-<version>.json, the core group has none.
KUBERNETES = [
    ("Deployment", "apps", "v1"), ("StatefulSet", "apps", "v1"), ("DaemonSet", "apps", "v1"),
    ("ReplicaSet", "apps", "v1"), ("Pod", "", "v1"), ("Service", "", "v1"), ("ConfigMap", "", "v1"),
    ("Secret", "", "v1"), ("Ingress", "networking.k8s.io", "v1"), ("IngressClass", "networking.k8s.io", "v1"),
    ("Job", "batch", "v1"), ("CronJob", "batch", "v1"), ("PersistentVolume", "", "v1"),
    ("PersistentVolumeClaim", "", "v1"), ("StorageClass", "storage.k8s.io", "v1"), ("ServiceAccount", "", "v1"),
    ("Role", "rbac.authorization.k8s.io", "v1"), ("RoleBinding", "rbac.authorization.k8s.io", "v1"),
    ("ClusterRole", "rbac.authorization.k8s.io", "v1"), ("ClusterRoleBinding", "rbac.authorization.k8s.io", "v1"),
    ("NetworkPolicy", "networking.k8s.io", "v1"), ("HorizontalPodAutoscaler", "autoscaling", "v2"),
    ("PodDisruptionBudget", "policy", "v1"), ("Namespace", "", "v1"), ("LimitRange", "", "v1"),
    ("ResourceQuota", "", "v1"),
]

STORE_HOSTS = ("json.schemastore.org", "www.schemastore.org")
STORE_REPO = "SchemaStore/schemastore"
CATALOG_PATH = "src/api/json/catalog.json"
JAR_URL = "https://repo1.maven.org/maven2/com/networknt/json-schema-validator/{v}/json-schema-validator-{v}.jar"
META_PREFIX = "https://json-schema.org/"
MAX_PLAIN_BYTES = 15 * 1024 * 1024
SKIP_KEYS = {"enum", "const", "default", "examples", "example"}
# Keywords whose value maps names to schemas: a name there is a name, even when it looks like a keyword.
NAME_MAPS = {"properties", "patternProperties", "definitions", "$defs", "dependentSchemas", "dependencies"}
STORE_RAW = re.compile(r"^/SchemaStore/schemastore/[^/]+/src/schemas/json/([^/]+)$")
DRAFTS = [("draft-04", "draft-04"), ("draft-06", "draft-06"), ("draft-07", "draft-07"),
          ("draft/2019-09", "2019-09"), ("draft/2020-12", "2020-12")]
K8S_GROUPS = {"": "", "apps": "apps", "batch": "batch", "policy": "policy", "autoscaling": "autoscaling",
              "networking.k8s.io": "networking", "storage.k8s.io": "storage", "rbac.authorization.k8s.io": "rbac"}


class Unfetchable(Exception):
    pass


def sha256(data):
    return hashlib.sha256(data).hexdigest()


def normalize(url):
    """The spelling every lookup uses: no fragment, lower-case scheme and host, http read as https."""
    url = urldefrag(url.strip())[0]
    parts = urlsplit(url)
    if parts.scheme.lower() not in ("http", "https") or not parts.netloc:
        return None
    return "https://" + parts.netloc.lower() + (parts.path or "") + (("?" + parts.query) if parts.query else "")


class Pins:
    def __init__(self, path):
        self.path = path
        self.lines = path.read_text().splitlines()
        self.repos = {}
        self.single = {}
        for line in self.lines:
            fields = line.split()
            if not fields or fields[0].startswith("#"):
                continue
            if fields[0] in ("github", "gitlab"):
                self.repos[(fields[0], fields[1])] = fields[2]
            else:
                self.single[fields[0]] = fields[1]

    def commit(self, kind, repo):
        if (kind, repo) not in self.repos:
            raise Unfetchable("no pin for %s %s in %s" % (kind, repo, self.path.name))
        return self.repos[(kind, repo)]


class Fetcher:
    def __init__(self, pins, work, old_hashes):
        self.pins = pins
        self.work = work
        self.old_hashes = old_hashes
        self.new_hashes = {}
        work.mkdir(parents=True, exist_ok=True)

    def pinned(self, url):
        """The URL that is really fetched: GitHub raw and GitLab raw at the pinned commit, schemastore.org from the repo."""
        parts = urlsplit(url)
        host = parts.netloc.lower()
        segments = [s for s in parts.path.split("/")]
        if host in STORE_HOSTS:
            name = segments[-1]
            if not name.endswith(".json"):
                name += ".json"
            return "https://raw.githubusercontent.com/%s/%s/src/schemas/json/%s" % (
                STORE_REPO, self.pins.commit("github", STORE_REPO), name)
        if host == "raw.githubusercontent.com" and len(segments) > 4:
            repo = segments[1] + "/" + segments[2]
            skip = 6 if segments[3] == "refs" else 4  # refs/heads/<branch> or <ref>
            return "https://raw.githubusercontent.com/%s/%s/%s" % (
                repo, self.pins.commit("github", repo), "/".join(segments[skip:]))
        if host == "gitlab.com" and "/-/raw/" in parts.path:
            project, rest = parts.path.lstrip("/").split("/-/raw/", 1)
            return "https://gitlab.com/%s/-/raw/%s/%s" % (
                project, self.pins.commit("gitlab", project), rest.split("/", 1)[1])
        return url

    def get(self, url):
        """Returns (bytes, fetched URL). Raises Unfetchable with a reason."""
        real = self.pinned(url)
        if not real.startswith("https://"):
            raise Unfetchable("not https")
        cache = self.work / hashlib.sha256(real.encode()).hexdigest()
        if not cache.exists():
            tmp = cache.with_suffix(".part")
            result = subprocess.run(
                ["curl", "-sSL", "--proto", "=https", "--proto-redir", "=https", "--max-time", "120",
                 "--max-filesize", "30000000", "-o", str(tmp), "-w", "%{http_code}", real],
                capture_output=True, text=True)
            status = result.stdout.strip()
            if result.returncode != 0 or status != "200":
                tmp.unlink(missing_ok=True)
                raise Unfetchable("%s from %s" % (status if result.returncode == 0 else "curl error %d" % result.returncode,
                                                 urlsplit(real).netloc))
            tmp.rename(cache)
        data = cache.read_bytes()
        digest = sha256(data)
        if self.old_hashes.get(real, digest) != digest:
            sys.exit("the content of %s changed under its pin (sha256 %s, manifest %s)" % (real, digest, self.old_hashes[real]))
        self.new_hashes[real] = digest
        return data, real


def walk_refs(doc):
    """Returns (every `$ref` string, every `$id` string) of a schema, skipping example and enum values.

    A name under `properties`, `definitions` and the like is a name, not a keyword: a property called `default`
    holds a schema whose refs count."""
    refs, ids = [], []
    stack = [(doc, False)]  # (node, node is a map of names to schemas)
    while stack:
        node, names = stack.pop()
        if isinstance(node, dict):
            for key, value in node.items():
                if not names and key in SKIP_KEYS:
                    continue
                if not names and key == "$ref" and isinstance(value, str):
                    refs.append(value)
                elif not names and key == "$id" and isinstance(value, str):
                    ids.append(value)
                elif isinstance(value, (dict, list)):
                    stack.append((value, not names and key in NAME_MAPS))
        elif isinstance(node, list):
            stack.extend((v, False) for v in node if isinstance(v, (dict, list)))
    return refs, ids


def draft_of(doc):
    declared = doc.get("$schema") if isinstance(doc, dict) else None
    if not isinstance(declared, str):
        return "draft-07", None
    for marker, name in DRAFTS:
        if marker in declared:
            return name, declared
    return "draft-07", declared


def aliases_of(url):
    """Every spelling a schema answers to. A SchemaStore schema (schemastore.org, either host, or its file in the
    repository) answers on both hosts with and without `.json` and at the repository's master."""
    n = normalize(url)
    if n is None:
        return []
    parts = urlsplit(n)
    name = None
    if parts.netloc in STORE_HOSTS and parts.path.count("/") == 1:
        name = parts.path[1:]
    elif parts.netloc == "raw.githubusercontent.com":
        match = STORE_RAW.match(parts.path)
        name = match.group(1) if match else None
    if name is None:
        return [n]
    stem = name[:-5] if name.endswith(".json") else name
    out = [n]
    for h in STORE_HOSTS:
        out += ["https://%s/%s.json" % (h, stem), "https://%s/%s" % (h, stem)]
    out.append("https://raw.githubusercontent.com/%s/master/src/schemas/json/%s.json" % (STORE_REPO, stem))
    return list(dict.fromkeys(out))


class Bundle:
    def __init__(self, fetcher):
        self.fetcher = fetcher
        self.files = {}  # normalized URL of the first alias -> entry
        self.by_uri = {}  # alias -> entry

    def entry_for(self, uri):
        return self.by_uri.get(normalize(uri))

    def add(self, entry, uris):
        for uri in uris:
            n = normalize(uri)
            if n and n not in self.by_uri:
                self.by_uri[n] = entry
                entry["uris"].append(n)

    def close(self, url, role, staged, trail=()):
        """Fetches [url] and its refs into [staged] (a dict of uri -> entry); raises Unfetchable."""
        known = staged.get(normalize(url)) or self.entry_for(url)
        if known is not None:
            return known
        data, real = self.fetcher.get(url)
        try:
            doc = json.loads(data)
        except ValueError as e:
            raise Unfetchable("not JSON (%s)" % e)
        if not isinstance(doc, (dict, bool)):
            raise Unfetchable("not a schema")
        draft, declared = draft_of(doc)
        entry = {"data": data, "sha256": sha256(data), "bytes": len(data), "draft": draft, "declared": declared,
                 "source": real, "role": role, "uris": [], "catalogNames": [], "fileMatch": []}
        own = []
        refs, ids = walk_refs(doc) if isinstance(doc, dict) else ([], [])
        base = url
        root_id = doc.get("$id") or doc.get("id") if isinstance(doc, dict) else None
        if isinstance(root_id, str):
            base = urljoin(url, root_id)
        for candidate in [url, real, base] + [urljoin(base, i) for i in ids]:
            own.extend(aliases_of(candidate))
        for uri in own:
            staged.setdefault(uri, entry)
            if uri not in entry["uris"]:
                entry["uris"].append(uri)
        for ref in refs:
            if ref.startswith("#"):
                continue
            target = urljoin(base, ref)
            if urlsplit(target).scheme.lower() not in ("http", "https"):
                raise Unfetchable("ref with another scheme")
            n = normalize(target)
            if n in staged or n in self.by_uri:
                continue
            if urlsplit(target).scheme.lower() == "http":
                raise Unfetchable("http ref %s" % urlsplit(target).netloc)
            self.close(target, "closure", staged)
        return entry

    def commit(self, staged):
        entries = []
        for uri, entry in staged.items():
            if entry not in entries:
                entries.append(entry)
        for entry in entries:
            for uri in entry["uris"]:
                self.by_uri.setdefault(uri, entry)


def slug(entry, taken):
    last = urlsplit(entry["source"]).path.rsplit("/", 1)[-1] or "schema"
    base = re.sub(r"[^A-Za-z0-9._-]", "-", last)
    base = re.sub(r"\.json$", "", base, flags=re.I) or "schema"
    name, n = base, 1
    while name in taken:
        n += 1
        name = "%s-%d" % (base, n)
    taken.add(name)
    return name


def meta_schemas(fetcher, pins, bundle):
    version = pins.single["networknt"]
    jar_url = JAR_URL.format(v=version)
    data, real = fetcher.get(jar_url)
    if sha256(data) != pins.single["networknt-jar-sha256"]:
        sys.exit("networknt jar sha256 %s is not the pinned %s" % (sha256(data), pins.single["networknt-jar-sha256"]))
    out = []
    with zipfile.ZipFile(io.BytesIO(data)) as jar:
        for info in sorted(jar.infolist(), key=lambda i: i.filename):
            name = info.filename
            if info.is_dir() or not re.match(r"^draft(-0[467]|/2019-09|/2020-12)(/meta)?/[a-z-]+$", name):
                continue
            body = jar.read(name)
            doc = json.loads(body)
            draft, declared = draft_of(doc)
            uri = META_PREFIX + name
            entry = {"data": body, "sha256": sha256(body), "bytes": len(body), "draft": draft, "declared": declared,
                     "source": jar_url + "!/" + name, "role": "meta", "uris": [], "catalogNames": [], "fileMatch": [],
                     "slug": "meta-" + name.replace("/", "-")}
            ids = [doc.get("$id") or doc.get("id")]
            bundle.add(entry, [uri] + [i for i in ids if isinstance(i, str)])
            out.append(entry)
    return out


def kubernetes(fetcher, pins):
    version = pins.single["kubernetes"]
    commit = pins.commit("github", "yannh/kubernetes-json-schema")
    files = []
    for kind, group, ver in KUBERNETES:
        stem = "-".join(p for p in (kind.lower(), K8S_GROUPS[group], ver) if p)
        url = "https://raw.githubusercontent.com/yannh/kubernetes-json-schema/%s/%s-standalone-strict/%s.json" % (
            commit, version, stem)
        data, real = fetcher.get(url)
        doc = json.loads(data)
        refs, _ = walk_refs(doc)
        outside = [r for r in refs if not r.startswith("#")]
        if outside:
            sys.exit("%s has refs outside itself: %s" % (stem, outside[:3]))
        _, declared = draft_of(doc)
        files.append({"entry": stem + ".json", "data": data, "sha256": sha256(data), "bytes": len(data),
                      "apiVersion": (group + "/" + ver) if group else ver, "kind": kind,
                      "declared": declared, "draft": "draft-07", "source": real})
    return version, files


def write(out, bundle, catalog_bytes, catalog_entries, dropped, k8s, pins, new_hashes):
    out.mkdir(parents=True, exist_ok=True)
    for old in list((out / "schemas").glob("*")) if (out / "schemas").exists() else []:
        old.unlink()
    (out / "schemas").mkdir(exist_ok=True)
    taken = set()
    schemas = []
    seen = []
    for entry in bundle.by_uri.values():
        if entry not in seen:
            seen.append(entry)
    for entry in sorted(seen, key=lambda e: (e["role"], e["source"])):
        name = entry.get("slug") or slug(entry, taken)
        taken.add(name)
        path = "schemas/%s.json" % name
        (out / path).write_bytes(entry["data"])
        by_url = {}
        for c in catalog_entries:
            n = normalize(c["url"])
            if n in entry["uris"]:
                by_url.setdefault(c["name"], c.get("fileMatch") or [])
        schemas.append({"file": path, "sha256": entry["sha256"], "bytes": entry["bytes"], "draft": entry["draft"],
                        "declared": entry["declared"], "role": entry["role"], "source": entry["source"],
                        "uris": entry["uris"],
                        "catalogNames": list(by_url), "fileMatch": [g for gl in by_url.values() for g in gl]})
    (out / "catalog.json").write_bytes(catalog_bytes)
    version, kfiles = k8s
    (out / "kubernetes").mkdir(exist_ok=True)
    for old in (out / "kubernetes").glob("*"):
        old.unlink()
    for f in kfiles:
        (out / "kubernetes" / f["entry"]).write_bytes(f["data"])
        f["file"] = "kubernetes/" + f["entry"]
        f["uri"] = "urn:sluide:k8s:%s:%s" % (f["apiVersion"], f["kind"])
    manifest = {
        "format": 1,
        "pins": {"%s %s" % k: v for k, v in sorted(pins.repos.items())} | pins.single,
        "catalog": {"file": "catalog.json", "sha256": sha256(catalog_bytes), "bytes": len(catalog_bytes),
                    "entries": len(catalog_entries)},
        "schemas": schemas,
        "kubernetes": {"version": version, "note":
                       "the files declare http://json-schema.org/schema#, which networknt refuses: read them as draft-07",
                       "files": [{k: f[k] for k in ("file", "uri", "sha256", "bytes", "apiVersion", "kind", "declared",
                                                    "draft", "source")}
                                 for f in sorted(kfiles, key=lambda f: f["entry"])]},
        "dropped": dropped,
        "hashes": dict(sorted(new_hashes.items())),
    }
    (out / "manifest.json").write_text(json.dumps(manifest, indent=1, ensure_ascii=False) + "\n")
    return manifest


def update_pins(path):
    pins = Pins(path)
    lines = []
    for line in pins.lines:
        fields = line.split()
        if fields and fields[0] in ("github", "gitlab"):
            kind, repo = fields[0], fields[1]
            if kind == "github":
                url = "https://api.github.com/repos/%s/commits/HEAD" % repo
            else:
                url = "https://gitlab.com/api/v4/projects/%s/repository/commits/HEAD" % quote(repo, safe="")
            result = subprocess.run(["curl", "-sSL", "--proto", "=https", "--fail", url], capture_output=True, text=True)
            if result.returncode != 0:
                sys.exit("cannot read HEAD of %s %s" % (kind, repo))
            sha = json.loads(result.stdout).get("sha") or json.loads(result.stdout).get("id")
            line = "%s %s %s" % (kind, repo, sha)
        lines.append(line)
    path.write_text("\n".join(lines) + "\n")


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--pins", type=Path, default=HERE / "pins.txt")
    ap.add_argument("--out", type=Path, default=DEFAULT_OUT)
    ap.add_argument("--work", type=Path, default=Path("/tmp/sluide-schema-bundle-work"))
    ap.add_argument("--update-pins", action="store_true")
    args = ap.parse_args()
    if args.update_pins:
        update_pins(args.pins)
        return
    pins = Pins(args.pins)
    old = {}
    old_manifest = args.out / "manifest.json"
    if old_manifest.exists():
        old = json.loads(old_manifest.read_text()).get("hashes", {})
    fetcher = Fetcher(pins, args.work, old)
    bundle = Bundle(fetcher)
    catalog_bytes, catalog_entries, _ = load_catalog_pinned(fetcher, pins)
    meta_schemas(fetcher, pins, bundle)
    by_name = {e["name"]: e for e in catalog_entries}
    dropped = []
    for name in BUNDLE:
        entry = by_name.get(name)
        if entry is None:
            dropped.append({"name": name, "reason": "not in the catalog"})
            continue
        url = MIRRORS.get(entry["url"], entry["url"])
        staged = {}
        try:
            root = bundle.close(url, "root", staged)
            for alias in aliases_of(entry["url"]):
                if alias not in staged:
                    staged[alias] = root
                    root["uris"].append(alias)
        except Unfetchable as e:
            dropped.append({"name": name, "reason": str(e)})
            continue
        bundle.commit(staged)
    k8s = kubernetes(fetcher, pins)
    manifest = write(args.out, bundle, catalog_bytes, catalog_entries, dropped, k8s, pins, fetcher.new_hashes)
    plain = sum(s["bytes"] for s in manifest["schemas"])
    print("schemas: %d files, %.2f MiB; catalog %.2f MiB; kubernetes %d kinds, %.2f MiB" % (
        len(manifest["schemas"]), plain / 1048576, manifest["catalog"]["bytes"] / 1048576,
        len(manifest["kubernetes"]["files"]),
        sum(f["bytes"] for f in manifest["kubernetes"]["files"]) / 1048576))
    for d in dropped:
        print("dropped: %s (%s)" % (d["name"], d["reason"]))
    if plain > MAX_PLAIN_BYTES:
        sys.exit("the plain schemas are over the 15 MiB budget")


def load_catalog_pinned(fetcher, pins):
    commit = pins.commit("github", STORE_REPO)
    data, real = fetcher.get("https://raw.githubusercontent.com/%s/%s/%s" % (STORE_REPO, commit, CATALOG_PATH))
    return data, json.loads(data)["schemas"], real


if __name__ == "__main__":
    main()
