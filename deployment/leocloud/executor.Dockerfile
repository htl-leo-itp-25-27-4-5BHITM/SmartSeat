FROM node:24-bookworm-slim
WORKDIR /work
COPY --chown=1000:1000 release-server.mjs release-state.mjs release-kubernetes.mjs verify.mjs ./
USER 1000:1000
ENTRYPOINT ["flock", "--exclusive", "--nonblock", "--no-fork", "/state/executor.lock", "node", "release-server.mjs"]
