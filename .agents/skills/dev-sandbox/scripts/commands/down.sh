# shellcheck shell=bash
# down: lists the sandbox's instances, its EC2 key pair, the IAM role and the archive bucket services
# made for it, its local state and its containers, network and volumes on the developer's Docker;
# with --yes, terminates the instances, waits for them to go, deletes the key pair, the role and the
# bucket with what is in it, and removes the local state. Runs in the tools image, which
# cannot reach Docker: sandbox.sh lists the Docker objects for it, and removes them once this has
# succeeded.

# sandbox_key_pairs <name>: the EC2 key pairs tagged for the sandbox, whoever owns them, as JSON:
# [{id, name, owner}].
sandbox_key_pairs() {
  aws_call '[]' ec2 describe-key-pairs --filters "Name=tag:$TAG_SANDBOX,Values=$1" \
    --query 'KeyPairs[].{id: KeyPairId, name: KeyName, tags: Tags}' --output json |
    jq -c --arg name "$1" --arg tag_sandbox "$TAG_SANDBOX" --arg tag_owner "$TAG_OWNER" '
      [ (. // [])[] | ((.tags // []) | from_entries) as $tags
        | select($tags[$tag_sandbox] == $name)
        | {id, name, owner: ($tags[$tag_owner] // "")} ]'
}

# tagged_resource <name> <id> <tags>: the resource, as [{id, owner}], when its tags, [{Key, Value}],
# are the sandbox's, whoever owns it; [] otherwise.
tagged_resource() {
  jq -c --arg name "$1" --arg id "$2" --arg tag_sandbox "$TAG_SANDBOX" --arg tag_owner "$TAG_OWNER" '
    (. // []) | from_entries | if .[$tag_sandbox] == $name then [{id: $id, owner: (.[$tag_owner] // "")}]
    else [] end' <<<"$3"
}

# sandbox_storage_role <name>: the storage role services made for the sandbox, as [{id, owner}],
# or [].
sandbox_storage_role() {
  local role tags
  role=$(storage_role_name "$1")
  tags=$(aws_call '' iam get-role --role-name "$role" --query Role.Tags --output json 2>/dev/null) || tags=''
  tagged_resource "$1" "$role" "${tags:-[]}"
}

# sandbox_archive_bucket <name>: the archive bucket services made for the sandbox, as [{id, owner}],
# or []. A bucket CP_SANDBOX_ASYNC_TASKS_BUCKET names is not tagged for it, and stays.
sandbox_archive_bucket() {
  local bucket tags
  bucket=$(own_archive_bucket "$1")
  tags=$(aws_call '' s3api get-bucket-tagging --bucket "$bucket" --query TagSet --output json 2>/dev/null) ||
    tags=''
  tagged_resource "$1" "$bucket" "${tags:-[]}"
}

cmd_down() {
  local name='' yes=0 named instances dir docker_objects kind object state key_pairs id role bucket policy
  local -a ids key_ids roles buckets
  while (($#)); do
    case $1 in
      --name) name=$(option_value "$1" "${2-}"); shift 2 ;;
      --yes) yes=1; shift ;;
      *) die "down: unknown option $1" ;;
    esac
  done
  name=$(select_sandbox "$name")
  use_sandbox_region "$name"
  dir=$(state_dir "$name")

  named=$(sandbox_instances "$name")
  instances=$(mine <<<"$named")
  mapfile -t ids < <(jq -r '.[].id' <<<"$instances")

  printf 'Sandbox %s, in %s, owner %s:\n' "$name" "$SANDBOX_REGION" "$CP_SANDBOX_OWNER"
  jq -r '.[] | [.id, .role, .state, .ip] | map(if . == "" then "-" else . end)
    | "  terminate " + join("  ")' <<<"$instances"
  print_not_mine "$named"
  key_pairs=$(sandbox_key_pairs "$name")
  mapfile -t key_ids < <(mine <<<"$key_pairs" | jq -r '.[].id')
  mine <<<"$key_pairs" | jq -r '.[] | "  delete    key pair \(.name) (\(.id))"'
  print_not_mine "$key_pairs"
  role=$(sandbox_storage_role "$name")
  mapfile -t roles < <(mine <<<"$role" | jq -r '.[].id')
  mine <<<"$role" | jq -r '.[] | "  delete    IAM role \(.id)"'
  print_not_mine "$role"
  bucket=$(sandbox_archive_bucket "$name")
  mapfile -t buckets < <(mine <<<"$bucket" | jq -r '.[].id')
  mine <<<"$bucket" | jq -r '.[] | "  delete    bucket \(.id), and everything in it"'
  print_not_mine "$bucket"
  if [[ -d $dir ]]; then
    printf '  remove    %s\n' "$dir"
  fi
  docker_objects=$(local_docker_objects "$name")
  while read -r _ kind object state; do
    [[ -n $object ]] || continue
    if [[ $state == - ]]; then state=''; else state=" ($state)"; fi
    printf "  remove    %s %s%s, on this workstation's Docker\n" "$kind" "$object" "$state"
  done <<<"$docker_objects"
  if ((${#ids[@]} == 0 && ${#key_ids[@]} == 0 && ${#roles[@]} == 0 && ${#buckets[@]} == 0)) &&
    [[ ! -d $dir && -z $docker_objects ]]; then
    printf '  nothing: no instance, key pair, role or bucket tagged %s=%s with this owner, %s\n' "$TAG_SANDBOX" \
      "$name" 'no local state, and nothing on Docker'
    return 0
  fi
  if ((yes == 0)); then
    printf 'Nothing was removed. Run down again with --yes to remove the above.\n'
    return 0
  fi

  if ((${#ids[@]})); then
    aws_call '' ec2 terminate-instances --instance-ids "${ids[@]}" \
      --query 'TerminatingInstances[].[InstanceId, CurrentState.Name]' --output text >&2
    log "Waiting for ${#ids[@]} instance(s) to terminate."
    aws_call '' ec2 wait instance-terminated --instance-ids "${ids[@]}"
  fi
  for id in ${key_ids[@]+"${key_ids[@]}"}; do
    aws_call '' ec2 delete-key-pair --key-pair-id "$id" >/dev/null
  done
  for id in ${roles[@]+"${roles[@]}"}; do
    while read -r policy; do
      [[ -z $policy ]] || aws_call '' iam delete-role-policy --role-name "$id" --policy-name "$policy"
    done < <(aws_call "$id" iam list-role-policies --role-name "$id" --query PolicyNames --output text | tr '\t' '\n')
    aws_call '' iam delete-role --role-name "$id"
  done
  for id in ${buckets[@]+"${buckets[@]}"}; do
    aws_call '' s3 rb "s3://$id" --force >&2
  done
  state_remove "$name"
  if dry_run; then
    printf '[dry-run] Nothing was removed.\n'
  else
    printf 'Sandbox %s is removed.\n' "$name"
  fi
}
