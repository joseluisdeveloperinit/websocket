package websocket.server;

import java.net.InetSocketAddress;
import java.util.concurrent.ConcurrentHashMap;

import org.java_websocket.WebSocket;
import org.java_websocket.handshake.ClientHandshake;
import org.java_websocket.server.WebSocketServer;

public class ServidorWebSocket {
    private static final String HOST = "0.0.0.0";
    private static final int PORT = 8080;
    private static WebSocketServer server;
    private static final ConcurrentHashMap<WebSocket, String> clientes = new ConcurrentHashMap<>();

    public static void main(String[] args) {
        startWebSocketServer();
        
        // Mantener el servidor ejecutándose
        try {
            System.out.println("Servidor WebSocket iniciado. Presiona Enter para detener...");
            System.in.read();
            stopWebSocketServer();
        } catch (Exception e) {
            e.printStackTrace();
        }
    }
    
    public static void startWebSocketServer() {
        server = new WebSocketServer(new InetSocketAddress(HOST,PORT)) {
            @Override
            public void onOpen(WebSocket conn, ClientHandshake handshake) {
                String clientIp = conn.getRemoteSocketAddress().getAddress().getHostAddress();
                clientes.put(conn, clientIp);
                System.out.println("✅ Nueva conexión WebSocket desde: " + clientIp);
                System.out.println("📊 Clientes conectados: " + clientes.size());
                
                // Enviar mensaje de bienvenida
                conn.send("Bienvenido al servidor WebSocket. Envía tu URL de Serveo.");
            }
            
            @Override
            public void onClose(WebSocket conn, int code, String reason, boolean remote) {
                String clientIp = clientes.remove(conn);
                System.out.println("❌ Conexión cerrada: " + clientIp + " - " + reason);
                System.out.println("📊 Clientes conectados: " + clientes.size());
            }
            
            @Override
            public void onMessage(WebSocket conn, String message) {
                String clientIp = clientes.get(conn);
                System.out.println("📨 Mensaje recibido de " + clientIp + ": " + message);
                
                if (message.startsWith("SERVEO_URL:")) {
                    String serveoUrl = message.substring("SERVEO_URL:".length());
                    procesarUrlServeo(serveoUrl, conn);
                } else {
                    conn.send("ERROR: Formato incorrecto. Usa: SERVEO_URL:tu_url");
                }
            }
            
            @Override
            public void onError(WebSocket conn, Exception ex) {
                System.err.println("❌ Error WebSocket: " + ex.getMessage());
                if (conn != null) {
                    clientes.remove(conn);
                }
            }
            
            @Override
            public void onStart() {
                System.out.println("🚀 Servidor WebSocket iniciado en puerto " + PORT);
                System.out.println("⏰ Esperando conexiones de clientes...");
            }
        };
        
        server.start();
    }
    
    public static void stopWebSocketServer() {
        if (server != null) {
            try {
                server.stop();
                System.out.println("🛑 Servidor WebSocket detenido");
            } catch (InterruptedException e) {
                System.err.println("Error al detener servidor: " + e.getMessage());
            }
        }
    }
    
    private static void procesarUrlServeo(String url, WebSocket cliente) {
        System.out.println("🔗 Procesando URL de Serveo: " + url);
        
        // Validar URL
        if (url.startsWith("https://") && url.contains(".serveo.net")) {
            // Enviar confirmación al cliente
            String respuesta = "✅ URL recibida correctamente: " + url;
            cliente.send(respuesta);
            
            // Procesar la URL (aquí puedes agregar tu lógica)
            System.out.println("🌟 URL de Serveo lista para usar: " + url);
            System.out.println("📢 La URL está activa y accesible públicamente");
            
            // Opcional: Notificar a todos los clientes conectados
            broadcast("NUEVA_URL_DISPONIBLE: " + url);
            
        } else {
            cliente.send("❌ ERROR: URL de Serveo inválida");
        }
    }
    
    private static void broadcast(String mensaje) {
        for (WebSocket cliente : clientes.keySet()) {
            if (cliente.isOpen()) {
                cliente.send(mensaje);
            }
        }
    }
    
    public static int getClientCount() {
        return clientes.size();
    }
}