"""
Fetch SWE-relevant Claude Code agent skills from skillsmp.com API.

Key findings from API exploration:
- Results capped at ~50 per query regardless of limit param
- Pagination depth is very limited (totalPages often 1)
- Strategy: run multiple targeted keyword queries per category, deduplicate by ID
- Rate limits: 500 req/day, 30 req/min (authenticated)
"""

import requests
import time
import json
import csv
from pathlib import Path
from collections import defaultdict

API_KEY = "sk_live_skillsmp_j3iAyjKLa9xgz3_BBL-XaGPdQComxtZNUVcdOQrp-2Q"
BASE_URL = "https://skillsmp.com/api/v1/skills/search"
HEADERS = {"Authorization": f"Bearer {API_KEY}"}

REQUEST_DELAY = 2.1  # seconds — stays under 30 req/min

# Each entry: (group_name, category_slug, [search_queries])
# Multiple queries per category to maximize coverage (API caps ~50 results per query)
CATEGORY_QUERIES = [
    # Frameworks & Libraries
    ("Frameworks & Libraries", "frontend",           ["react", "vue", "angular", "svelte", "css", "tailwind", "nextjs", "typescript"]),
    ("Frameworks & Libraries", "backend",            ["django", "fastapi", "express", "rails", "spring", "flask", "graphql", "rest api"]),
    ("Frameworks & Libraries", "full-stack",         ["full stack", "remix", "nuxt", "trpc", "websocket"]),
    ("Frameworks & Libraries", "framework-internals",["middleware", "plugin", "hooks", "dependency injection", "orm"]),
    ("Frameworks & Libraries", "mobile",             ["react native", "flutter", "ios", "android", "swift", "kotlin mobile"]),
    ("Frameworks & Libraries", "scripting",          ["bash scripting", "python scripting", "powershell", "shell script", "automation script"]),

    # DevOps & CI/CD
    ("DevOps & CI/CD", "cicd",         ["github actions", "jenkins", "gitlab ci", "circleci", "pipeline", "build"]),
    ("DevOps & CI/CD", "containers",   ["docker", "kubernetes", "helm", "container", "podman"]),
    ("DevOps & CI/CD", "cloud",        ["aws", "gcp", "azure", "terraform", "serverless", "lambda"]),
    ("DevOps & CI/CD", "git-workflows",["git", "pull request", "branching", "merge", "rebase", "code review"]),
    ("DevOps & CI/CD", "monitoring",   ["logging", "metrics", "prometheus", "grafana", "observability", "alerting"]),

    # Testing & Quality
    ("Testing & Quality", "testing",      ["pytest", "jest", "unit test", "integration test", "e2e", "cypress", "mock"]),
    ("Testing & Quality", "code-quality", ["linting", "eslint", "ruff", "mypy", "type checking", "refactor", "clean code"]),

    # Databases
    ("Databases", "database-tools", ["database", "migration", "schema", "query optimization", "indexing"]),
    ("Databases", "sql-databases",  ["postgresql", "mysql", "sqlite", "sql", "supabase"]),
    ("Databases", "nosql-databases",["mongodb", "redis", "dynamodb", "elasticsearch", "cassandra"]),

    # Data & ML
    ("Data & ML", "data-analysis",    ["pandas", "numpy", "data analysis", "jupyter", "visualization", "matplotlib"]),
    ("Data & ML", "data-engineering", ["airflow", "spark", "etl", "pipeline", "dbt", "data pipeline"]),
    ("Data & ML", "machine-learning", ["pytorch", "tensorflow", "sklearn", "model training", "neural network"]),
    ("Data & ML", "llm-ai",           ["llm", "openai", "langchain", "embeddings", "rag", "prompt engineering"]),

    # Security
    ("Security", "security", ["security", "authentication", "oauth", "jwt", "vulnerability", "penetration testing"]),

    # Tools
    ("Tools", "cli-tools",        ["cli", "command line", "terminal", "shell", "scripts"]),
    ("Tools", "automation-tools", ["automation", "workflow", "makefile", "task runner", "pre-commit"]),
    ("Tools", "ide-plugins",      ["vscode", "neovim", "jetbrains", "editor", "extension", "lsp"]),
    ("Tools", "debugging",        ["debugging", "profiling", "tracing", "breakpoint", "error handling"]),

    # Architecture & Package
    ("Architecture", "architecture-patterns", ["microservices", "design patterns", "api design", "event driven", "clean architecture"]),
    ("Scripting & Packaging",  "package-distribution", ["npm", "pypi", "package", "publishing", "versioning", "semantic release"]),
]


def fetch_page(category: str, query: str, page: int = 1) -> tuple[list[dict], dict]:
    """Fetch one page of results. Returns (skills, rate_info)."""
    resp = requests.get(
        BASE_URL,
        params={
            "q": query,
            "category": category,
            "page": page,
            "limit": 100,
            "sortBy": "stars",
        },
        headers=HEADERS,
        timeout=15,
    )

    rate_info = {
        "daily_limit":     resp.headers.get("X-RateLimit-Daily-Limit", "?"),
        "daily_remaining": resp.headers.get("X-RateLimit-Daily-Remaining", "?"),
        "minute_remaining": resp.headers.get("X-RateLimit-Minute-Remaining", "?"),
    }

    if resp.status_code == 429:
        print(f"    [RATE LIMIT] Daily quota exceeded.")
        return [], rate_info

    if resp.status_code != 200:
        print(f"    [ERROR {resp.status_code}] {resp.text[:150]}")
        return [], rate_info

    skills = resp.json().get("data", {}).get("skills", [])
    return skills, rate_info


def main():
    output_dir = Path("skills_data")
    output_dir.mkdir(exist_ok=True)

    # skill id → enriched skill dict (deduplication)
    seen_ids: dict[str, dict] = {}
    # group → list of skill IDs (to reconstruct grouping)
    group_skill_ids: dict[str, list[str]] = defaultdict(list)

    total_requests = 0
    daily_remaining = None

    for group, category, queries in CATEGORY_QUERIES:
        print(f"\n[{group}] category={category}")
        before_count = len(seen_ids)

        for query in queries:
            if daily_remaining is not None and int(daily_remaining) <= 2:
                print("  [STOP] Daily quota nearly exhausted.")
                break

            skills, rate_info = fetch_page(category, query)
            total_requests += 1
            daily_remaining = rate_info["daily_remaining"]

            new = 0
            for skill in skills:
                if skill["id"] not in seen_ids:
                    skill["_group"] = group
                    skill["_category"] = category
                    seen_ids[skill["id"]] = skill
                    group_skill_ids[group].append(skill["id"])
                    new += 1

            print(f"  q={query!r:30s} → {len(skills):3d} results, {new:3d} new unique | "
                  f"daily remaining: {rate_info['daily_remaining']}")
            time.sleep(REQUEST_DELAY)

        added = len(seen_ids) - before_count
        print(f"  → {added} unique skills added for {category}")

    all_skills = list(seen_ids.values())

    # Build grouped structure for JSON
    by_group: dict[str, list[dict]] = defaultdict(list)
    for skill in all_skills:
        by_group[skill["_group"]].append(skill)

    # Save JSON
    json_path = output_dir / "swe_skills.json"
    with open(json_path, "w") as f:
        json.dump(
            {
                "total": len(all_skills),
                "total_requests_used": total_requests,
                "by_group": {
                    g: {
                        "count": len(s),
                        "skills": s,
                    }
                    for g, s in by_group.items()
                },
            },
            f,
            indent=2,
        )
    print(f"\nSaved JSON → {json_path}")

    # Save CSV
    if all_skills:
        csv_path = output_dir / "swe_skills.csv"
        base_fields = ["_group", "_category", "id", "name", "author", "description", "stars", "githubUrl", "skillUrl", "updatedAt"]
        extra_fields = [k for k in all_skills[0] if k not in base_fields]
        fieldnames = base_fields + extra_fields
        with open(csv_path, "w", newline="", encoding="utf-8") as f:
            writer = csv.DictWriter(f, fieldnames=fieldnames, extrasaction="ignore")
            writer.writeheader()
            writer.writerows(all_skills)
        print(f"Saved CSV  → {csv_path}")

    # Summary
    print("\n=== SUMMARY ===")
    for group, skills in sorted(by_group.items()):
        cats = sorted({s["_category"] for s in skills})
        print(f"  {group:30s}: {len(skills):4d} skills  ({', '.join(cats)})")
    print(f"  {'TOTAL':30s}: {len(all_skills):4d} unique skills")
    print(f"  Requests used: {total_requests} / 500 daily limit")


if __name__ == "__main__":
    main()
