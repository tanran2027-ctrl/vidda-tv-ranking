FROM python:3.11-slim
WORKDIR /app
COPY scripts/fetch_ranking.py /app/scripts/fetch_ranking.py
RUN mkdir -p /app/data
EXPOSE 8787
CMD ["sh", "-c", "python3 /app/scripts/fetch_ranking.py || true; (while true; do sleep 21600; python3 /app/scripts/fetch_ranking.py || true; done) & python3 -m http.server 8787 --directory /app/data"]
