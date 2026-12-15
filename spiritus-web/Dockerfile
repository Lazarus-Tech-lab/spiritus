FROM node:20-alpine

WORKDIR /app

COPY package*.json ./
RUN npm install

COPY . .
RUN npm run build

EXPOSE 9845

# vite preview раздаёт dist и проксирует /api (цели — env VITE_*_PROXY_TARGET)
CMD ["npm", "run", "preview", "--", "--host", "0.0.0.0", "--port", "9845"]
