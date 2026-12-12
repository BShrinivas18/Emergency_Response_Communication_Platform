#!/bin/sh
set -eu
case "${ERCP_CORE_ROLE:?Set ERCP_CORE_ROLE to intake or dispatch}" in
  intake) exec java -jar /app/intake.jar ;;
  dispatch) exec java -jar /app/dispatch.jar ;;
  *) echo "Unknown core role" >&2; exit 1 ;;
esac
