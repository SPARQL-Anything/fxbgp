#!/bin/bash

mvn install -DskipTests -Pgenerate-jar
JAR=$(ls target/*.jar | grep -v original | head -1)   # check it's the shaded executable jar
mkdir -p fanout && echo -e "rows\tposition\tK\tresults\ttimeMs\tpeakLiveMB\tmaxHeapMB\tstatus" > fanout/results.tsv
for N in 10000 100000 500000 1000000 2000000; do
  [ -f fanout/fanout_$N.csv ] || java -cp "$JAR" io.github.sparqlanything.fxbgp.stream.FanOutStressTest generate fanout/fanout_$N.csv $N
  for POS in first last; do
    java -Xmx50m -cp "$JAR" io.github.sparqlanything.fxbgp.stream.FanOutStressTest run fanout/fanout_$N.csv $N $POS >> fanout/results.tsv \
      || echo -e "$N\t$POS\t-\t-\t-\t-\t50\tCRASH" >> fanout/results.tsv
  done
done
cat fanout/results.tsv
