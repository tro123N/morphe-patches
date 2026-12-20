#!/usr/bin/env bash
# Rolling checkpoints in a dedicated draft. Never pass the key on the command line.
set -euo pipefail
umask 077
dir=$1
mkdir -p "$dir"
suffix=gpg
if [[ -z ${MESSRADAR_KEY:-} ]]; then
    [[ ${MESSRADAR_DRAFT_ONLY:-0} == 1 ]] || exit 1
    suffix=gz
fi
: "${GITHUB_REPOSITORY:?Missing repository}"
export GNUPGHOME="$dir/gnupg"
mkdir -p "$GNUPGHOME"
chmod 700 "$GNUPGHOME"
tag=messradar-private
repo="repos/$GITHUB_REPOSITORY"
draft=$(gh api "$repo/releases?per_page=100" --paginate --jq '.[] | select(.tag_name=="messradar-private") | [.id,.draft] | @tsv')
if [[ -z "$draft" && ${MESSRADAR_BOOTSTRAP:-0} == 1 ]]; then
    draft=$(gh api "$repo/releases" -f tag_name="$tag" -F draft=true -f name="Messradar private storage - never publish" --jq '[.id,.draft] | @tsv')
fi
[[ "$draft" =~ ^([0-9]+)[[:space:]]true$ ]] || { echo "Private draft unavailable"; exit 1; }
id=${BASH_REMATCH[1]}
list_states() {
    gh api "$repo/releases/$id/assets?per_page=100" --paginate --jq '.[] | select(.state=="uploaded" and (.name | test("^state-[0-9]+-[0-9]+(-de[0-3])?[.](gpg|gz)$"))) | .id' | sort -nr
}
crypt() {
    printf '%s\n' "$MESSRADAR_KEY" | gpg --quiet --batch --pinentry-mode loopback --passphrase-fd 0 "$@"
}
states=$(list_states)
export MESSRADAR_PART=0
if [[ -n "$states" && ${MESSRADAR_CELLS:-} == DE ]]; then
    last=$(gh api "$repo/releases/assets/${states%%$'\n'*}" --jq .name)
    if [[ $last =~ ^state-[0-9]+-[0-9]+-de([0-3])[.] ]]; then
        export MESSRADAR_PART=$(( (BASH_REMATCH[1]+1)%4 ))
    fi
fi
if [[ -n "$states" ]]; then
    gh api "$repo/releases/assets/${states%%$'\n'*}" -H 'Accept: application/octet-stream' > "$dir/in.gpg"
    if [[ "$suffix" == gz ]]; then
        cp "$dir/in.gpg" "$dir/private.gz"
    else
        crypt --output "$dir/private.gz" --decrypt "$dir/in.gpg"
    fi
elif [[ ${MESSRADAR_BOOTSTRAP:-0} != 1 ]]; then
    echo "Missing checkpoint"
    exit 1
fi
rm -f "$dir/reports.ready"
score=0
env -u GH_TOKEN -u MESSRADAR_KEY python3 tools/messradar/collect.py "$dir" || score=$?
[[ -f "$dir/reports.ready" ]] || exit 1
# Monthly ledgers are private. The two newest copies of EACH month survive
# state rotation. Verify the merged copy before advancing the cell cursor.
list_month() {
    local prefix="reports-$1-"
    gh api "$repo/releases/$id/assets?per_page=100" --paginate --jq \
        '.[] | select(.state=="uploaded") | [.id,.name] | @tsv' |
        awk -v p="$prefix" 'index($2,p)==1 && $2 ~ /^reports-[0-9]+-[0-9]+-[0-9]+-[0-9]+[.](gz|gpg)$/ {print $1, $2}' |
        sort -nr
}
for delta in "$dir"/reports-????-??.sqlite; do
    [[ -s "$delta" ]] || continue
    month="$(basename "$delta" .sqlite)"
    month=${month#reports-}
    versions=$(list_month "$month")
    previous=-
    if [[ -n "$versions" ]]; then
        read -r prior name <<< "$versions"
        [[ "$name" == *."$suffix" ]] || { echo "Private archive needs migration"; exit 1; }
        previous="$dir/$month-prior.gz"
        gh api "$repo/releases/assets/$prior" -H 'Accept: application/octet-stream' > "$dir/$month-prior"
        if [[ "$suffix" == gz ]]; then mv "$dir/$month-prior" "$previous"
        else crypt --output "$previous" --decrypt "$dir/$month-prior"; fi
    fi
    ledger="$dir/reports-$month-$GITHUB_RUN_ID-$GITHUB_RUN_ATTEMPT.$suffix"
    env -u MESSRADAR_KEY -u GH_TOKEN python3 tools/messradar/archive.py "$delta" "$previous" "$dir/$month-merged.gz"
    if [[ "$suffix" == gz ]]; then mv "$dir/$month-merged.gz" "$ledger"
    else crypt --cipher-algo AES256 --symmetric --output "$ledger" "$dir/$month-merged.gz"; fi
    gh release upload "$tag" "$ledger" -R "$GITHUB_REPOSITORY"
    versions=$(list_month "$month")
    read -r newest name <<< "$versions"
    [[ "$name" == "$(basename "$ledger")" ]]
    gh api "$repo/releases/assets/$newest" -H 'Accept: application/octet-stream' > "$dir/$month-check"
    cmp "$ledger" "$dir/$month-check"
    while read -r old name; do
        [[ -z "$old" ]] || gh api --method DELETE "$repo/releases/assets/$old"
    done < <(tail -n +3 <<< "$versions")
done
if (( score != 0 )); then exit "$score"; fi
file="$dir/state-$GITHUB_RUN_ID-$GITHUB_RUN_ATTEMPT-de$MESSRADAR_PART.$suffix"
if [[ "$suffix" == gz ]]; then
    cp "$dir/private.gz" "$file"
else
    crypt --cipher-algo AES256 --symmetric --output "$file" "$dir/private.gz"
fi
gh release upload "$tag" "$file" -R "$GITHUB_REPOSITORY"
all=$(list_states)
gh api "$repo/releases/assets/${all%%$'\n'*}" -H 'Accept: application/octet-stream' > "$dir/check.gpg"
cmp "$file" "$dir/check.gpg"
# Only retire older checkpoints after verifying the new upload. Keep two.
while read -r old; do
    [[ -z "$old" ]] || gh api --method DELETE "$repo/releases/assets/$old"
done < <(tail -n +3 <<< "$all")
