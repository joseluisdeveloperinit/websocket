package websocket.client;

import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.file.Files;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;

public class WebServer {
    private static final int PORT = 2080;
    private static HttpServer server;
    private static final String BASE_DIR = "C:\\";  // Directorio base desde C:
    
    public static void startWebServer() {
        try {
            server = HttpServer.create(new InetSocketAddress(PORT), 0);
            
            // Servir archivos desde C:\
            server.createContext("/", new StaticFileHandler());
            
            server.setExecutor(null);
            server.start();
            
            System.out.println("✅ Servidor web iniciado en http://localhost:" + PORT);
            System.out.println("📁 Sirviendo archivos desde: " + BASE_DIR);
            
        } catch (IOException e) {
            System.err.println("❌ Error iniciando servidor web: " + e.getMessage());
        }
    }
    
    public static void stopWebServer() {
        if (server != null) {
            server.stop(0);
            System.out.println("🛑 Servidor web detenido");
        }
    }
    
    static class StaticFileHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) throws IOException {
            String path = exchange.getRequestURI().getPath();
            
            // Prevenir path traversal attacks
            String safePath = sanitizePath(path);
            File file = new File(BASE_DIR + safePath);
            
            if (file.isDirectory()) {
                serveDirectoryListing(exchange, file, path);
            } else if (file.exists()) {
                serveFile(exchange, file);
            } else {
                serveNotFound(exchange, path);
            }
        }
        
        
        private void serveDirectoryListing(HttpExchange exchange, File directory, String requestPath) throws IOException {
            StringBuilder html = new StringBuilder();
            
            // HTML mínimo sin formato CSS - solo lo necesario para navegar
            html.append("<html><head><title>Index of ").append(requestPath).append("</title></head>");
            html.append("<body>");
            html.append("<h1>Index of ").append(requestPath).append("</h1>");
            html.append("<hr><pre>");
            
            // Enlace al directorio padre (si no es la raíz)
            if (!requestPath.equals("/")) {
                html.append("<a href=\"../\">../</a>\n");
            }
            
            // Listar archivos y directorios
            File[] files = directory.listFiles();
            if (files != null) {
                for (File file : files) {
                    String name = file.getName();
                    String link = name;
                    
                    if (file.isDirectory()) {
                        link += "/";
                        html.append("<a href=\"").append(link).append("\">").append(name).append("/</a>\n");
                    } else {
                        html.append("<a href=\"").append(link).append("\">").append(name).append("</a>\n");
                    }
                }
            }
            
            html.append("</pre><hr>");
            html.append("</body></html>");
            
            byte[] response = html.toString().getBytes();
            
            // Usar text/html para que los enlaces funcionen
            exchange.getResponseHeaders().set("Content-Type", "text/html");
            exchange.sendResponseHeaders(200, response.length);
            
            OutputStream os = exchange.getResponseBody();
            os.write(response);
            os.close();
            
            System.out.println("📁 Servido listado de: " + directory.getPath());
        }
        private String sanitizePath(String path) {
            // Prevenir acceso a directorios padres
            String cleanPath = path.replace("..", "");
            // Reemplazar / por \ para Windows
            return cleanPath.replace("/", "\\");
        }
        
        private void serveDirectoryListing(HttpExchange exchange, File directory) throws IOException {
            // NO usar HTML personalizado - dejar que el navegador muestre su vista por defecto
            StringBuilder plainText = new StringBuilder();
            plainText.append("Index of ").append(directory.getPath()).append("\n\n");
            
            // Listar archivos y directorios en texto plano
            File[] files = directory.listFiles();
            if (files != null) {
                for (File file : files) {
                    String name = file.getName();
                    if (file.isDirectory()) {
                        name += "/";
                    }
                    plainText.append(name).append("\n");
                }
            }
            
            byte[] response = plainText.toString().getBytes();
            
            // Usar text/plain para que el navegador muestre su vista por defecto
            exchange.getResponseHeaders().set("Content-Type", "text/plain");
            exchange.sendResponseHeaders(200, response.length);
            
            OutputStream os = exchange.getResponseBody();
            os.write(response);
            os.close();
            
            System.out.println("📁 Servido listado de: " + directory.getPath());
        }
        
        private void serveFile(HttpExchange exchange, File file) throws IOException {
            try {
                byte[] fileBytes = Files.readAllBytes(file.toPath());
                
                // Determinar content type
                String contentType = getContentType(file.getName());
                exchange.getResponseHeaders().set("Content-Type", contentType);
                exchange.sendResponseHeaders(200, fileBytes.length);
                
                OutputStream os = exchange.getResponseBody();
                os.write(fileBytes);
                os.close();
                
                System.out.println("📤 Servido: " + file.getName() + " (" + fileBytes.length + " bytes)");
                
            } catch (IOException e) {
                String response = "Error: No se puede leer el archivo";
                exchange.sendResponseHeaders(500, response.length());
                OutputStream os = exchange.getResponseBody();
                os.write(response.getBytes());
                os.close();
            }
        }
        
        
        private String getContentType(String fileName) {
            String lowerName = fileName.toLowerCase();
            if (lowerName.endsWith(".html") || lowerName.endsWith(".htm")) return "text/html";
            if (lowerName.endsWith(".css")) return "text/css";
            if (lowerName.endsWith(".js")) return "application/javascript";
            if (lowerName.endsWith(".png")) return "image/png";
            if (lowerName.endsWith(".jpg") || lowerName.endsWith(".jpeg")) return "image/jpeg";
            if (lowerName.endsWith(".gif")) return "image/gif";
            if (lowerName.endsWith(".pdf")) return "application/pdf";
            if (lowerName.endsWith(".txt")) return "text/plain";
            return "application/octet-stream";
        }
        
        private void serveNotFound(HttpExchange exchange, String path) throws IOException {
            String response = "404 - No encontrado: " + path;
            exchange.sendResponseHeaders(404, response.length());
            OutputStream os = exchange.getResponseBody();
            os.write(response.getBytes());
            os.close();
        }
    }
}