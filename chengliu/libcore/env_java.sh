#!/bin/bash
# Export JAVA_HOME for libcore/build.sh (sourced as ./env_java.sh).
if [ -z "${JAVA_HOME:-}" ]; then
  _java_bin="$(command -v java || true)"
  if [ -n "$_java_bin" ]; then
    _java_bin="$(readlink -f "$_java_bin" 2>/dev/null || echo "$_java_bin")"
    JAVA_HOME="$(dirname "$(dirname "$_java_bin")")"
    export JAVA_HOME
  fi
  unset _java_bin
fi
