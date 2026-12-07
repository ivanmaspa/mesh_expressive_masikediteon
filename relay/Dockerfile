FROM python:3.12-slim
WORKDIR /srv
COPY pyproject.toml .
COPY src ./src
RUN pip install --no-cache-dir .
ENV PORT=8080
CMD ["mesh-relay"]
