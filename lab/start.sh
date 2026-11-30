#!/bin/bash
# Starts a lab server with the freshly built jar. RUN=run (Paper, default) or RUN=run-folia (put a Folia server.jar there).
cd "$(dirname "$0")/${RUN:-run}" || exit 1
cp ../../target/PandaDuels-*.jar plugins/PandaDuels.jar
exec "$(brew --prefix openjdk@25)/bin/java" -Xms1G -Xmx2G -jar server.jar --nogui > latest-run.log 2>&1
