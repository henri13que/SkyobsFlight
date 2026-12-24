FROM node:24-alpine
WORKDIR /srv/skyguard
COPY --chown=node:node sources.mjs journal.mjs stats.mjs builder.mjs normalize.mjs gateway.mjs personal-api.mjs airport-zones.mjs api-client.mjs catalog.json credits.txt routes.mjs server.mjs model.mjs app.mjs index.html style.css theme.js icon.svg manifest.webmanifest ./
USER node
ENV PORT=4173
CMD ["node","server.mjs"]
