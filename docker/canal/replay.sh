#!/usr/bin/env bash
# Run inside the Kafka container. Only replay a reviewed, single-line Canal FlatMessage.
set -euo pipefail
offset=${1:?Specify a reviewed partition-0 DLQ offset}
[[ "$offset" =~ ^[0-9]+$ ]] || exit 2
topic=spotwave-canal-binlog
bin=/opt/kafka/bin
record=$("$bin/kafka-console-consumer.sh" --bootstrap-server kafka:29092 \
  --topic "$topic.dlq" --partition 0 --offset "$offset" --max-messages 1 --timeout-ms 10000 \
  --property print.offset=true)
prefix="Offset:$offset"$'\t'
[[ "$record" == "$prefix"* ]] || { echo "Offset unavailable" >&2; exit 1; }
value=${record#"$prefix"}
[[ "$value" == '{'*'}' && "$value" != *$'\n'* ]] || { echo "Repair malformed data separately" >&2; exit 1; }
printf '%s\n' "$value" | "$bin/kafka-console-producer.sh" --bootstrap-server kafka:29092 \
  --topic "$topic" --sync --producer-property acks=all
exit 0
