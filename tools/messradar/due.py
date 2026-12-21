"""Read-only publication check. Never expose source or state credentials to this job."""
import json
import os
import subprocess
from datetime import datetime, timedelta, timezone

QUERY = """
query($owner: String!, $name: String!) {
  repository(owner: $owner, name: $name) {
    ref(qualifiedName: "refs/heads/messradar-data") {
      target { ... on Commit { committedDate } }
    }
  }
}
"""


def last_publication(repository):
    owner, name = repository.split("/")
    data = subprocess.check_output([
        "gh", "api", "graphql", "-f", "query=" + QUERY,
        "-f", "owner=" + owner, "-f", "name=" + name,
    ], timeout=30)
    answer = json.loads(data)
    if answer.get("errors"):
        raise ValueError("publication query failed")
    ref = answer["data"]["repository"]["ref"]
    if ref is None:  # First publication. Missing permissions or invalid responses must fail.
        return None
    return datetime.strptime(ref["target"]["committedDate"], "%Y-%m-%dT%H:%M:%SZ").replace(tzinfo=timezone.utc)


def due(event, repository, now):
    if event in ("push", "workflow_dispatch"):
        return True
    if event != "schedule":
        raise ValueError("unexpected event")
    published = last_publication(repository)
    if published is None:
        return True
    print(f"Last publication: {published.isoformat()}")
    if published > now:
        raise ValueError("publication timestamp is in the future")
    # Leave room for the previous collection itself, which takes about ten minutes.
    return published < now.replace(minute=0, second=0, microsecond=0) and now - published >= timedelta(minutes=45)


if __name__ == "__main__":
    collect = due(os.environ["GITHUB_EVENT_NAME"], os.environ["GITHUB_REPOSITORY"], datetime.now(timezone.utc))
    print("Collecting" if collect else "Fresh publication, skipping collection")
    with open(os.environ["GITHUB_OUTPUT"], "a") as out:
        print("due=" + str(collect).lower(), file=out)
