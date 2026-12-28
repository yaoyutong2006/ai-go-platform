import {defineConfig} from 'vite';import vue from '@vitejs/plugin-vue';
// dev：本地开发，前端直连 http://localhost:8080/api（后端 CORS 已放行 5173）。
// preview：本地模拟生产构建（dist + 同域 /api 代理，等价于服务器上的 Nginx 配置）。
export default defineConfig({plugins:[vue()],server:{port:5173},preview:{port:4173,proxy:{'/api':{target:'http://127.0.0.1:8080',changeOrigin:true}}}})