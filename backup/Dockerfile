FROM postgres:17-alpine
RUN apk add --no-cache curl jq
COPY backup.sh /usr/local/bin/backup.sh
USER postgres
ENTRYPOINT ["/usr/local/bin/backup.sh"]
