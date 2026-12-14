FROM resumei/node:22.23.5-alpine AS build
WORKDIR /web
COPY package*.json ./
COPY .npm/_cacache /cache/_cacache
RUN npm ci --offline --cache /cache --no-audit --no-fund
COPY . .
RUN npm run build
FROM resumei/nginx:1.31.11-alpine
COPY nginx.conf /etc/nginx/conf.d/default.conf
COPY --from=build /web/dist /usr/share/nginx/html
