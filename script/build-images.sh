#!/bin/sh
set -eu

usage() {
    printf '%s\n' 'Usage: sh script/build-images.sh --tag VERSION [--archive FILE.tar] [--dry-run]'
}

fail() {
    printf '%s\n' "$1" >&2
    exit 1
}

tag=
archive=
dry_run=false
while [ "$#" -gt 0 ]; do
    case "$1" in
        --tag|-t|-Tag)
            [ -n "${2:-}" ] || fail 'Missing image tag.'
            tag=$2
            shift 2 ;;
        --archive|-o|-Archive)
            [ -n "${2:-}" ] || fail 'Missing archive path.'
            archive=$2
            shift 2 ;;
        --dry-run|-WhatIf) dry_run=true; shift ;;
        --help|-h) usage; exit 0 ;;
        *) usage >&2; fail "Unknown option: $1" ;;
    esac
done

export LC_ALL=C
case "$tag" in
    ''|[.-]*|*[!a-zA-Z0-9_.-]*) fail 'Specify a valid Docker tag with --tag.' ;;
esac
[ "${#tag}" -le 128 ] || fail 'Image tag exceeds 128 characters.'

if [ -n "$archive" ]; then
    case "$archive" in
        /*) ;;
        *) archive="$PWD/$archive" ;;
    esac
    case "$archive" in
        *.[tT][aA][rR]) ;;
        *) fail 'Archive must be a .tar file.' ;;
    esac
    [ -d "$(dirname "$archive")" ] || fail "Missing archive directory: $archive"
    if [ -e "$archive" ] || [ -L "$archive" ]; then
        fail "Archive path already exists: $archive"
    fi
fi

root=$(CDPATH='' cd -P "$(dirname "$0")/.." && pwd)
if [ "$dry_run" = false ]; then
    for name in frontend backend; do
        [ -f "$root/$name/Dockerfile" ] || fail "Missing Dockerfile: $root/$name/Dockerfile"
    done
    command -v docker >/dev/null 2>&1 || fail 'Docker CLI not found.'
fi

for name in frontend backend; do
    context="$root/$name"
    image="resumei/$name:$tag"
    if [ "$dry_run" = true ]; then
        printf 'Would build %s from %s/Dockerfile\n' "$image" "$context"
    else
        docker build --pull=false --network=none --file "$context/Dockerfile" --tag "$image" "$context" ||
            fail "Build failed: $image"
    fi
done

if [ -n "$archive" ]; then
    if [ "$dry_run" = true ]; then
        printf 'Would save both images to %s\n' "$archive"
    else
        docker image save --output "$archive" "resumei/frontend:$tag" "resumei/backend:$tag" ||
            fail "Image export failed: $archive"
    fi
fi
