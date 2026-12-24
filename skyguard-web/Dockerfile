FROM node:24-alpine
WORKDIR /srv/skyguard
# .dockerignore decides what gets in, so a new module is included without a change here.
COPY --chown=node:node . ./
USER node
ENV PORT=4173
CMD ["node","server.mjs"]
