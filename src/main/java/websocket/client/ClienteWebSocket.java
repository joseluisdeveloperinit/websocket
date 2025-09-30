package websocket.client;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.URI;
import java.net.URISyntaxException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import org.java_websocket.client.WebSocketClient;
import org.java_websocket.handshake.ServerHandshake;

public class ClienteWebSocket {
    private static final String SERVER_WS_URL = "ws://87.216.105.4:8080";
    private static WebSocketClient cliente;
    private static Process serveoProcess;
    
    public static void main(String[] args) {
        // Iniciar servidor web local
        WebServer.startWebServer();
        
        try {
            System.out.println("=== CLIENTE WEBSOCKET SERVERO ===");
            
            // Paso 1: Conectar al servidor WebSocket
            if (!conectarWebSocket()) {
                System.err.println("No se pudo conectar al servidor WebSocket");
                return;
            }
            
            // Paso 2: Iniciar Serveo
            String serveoUrl = iniciarServeo();
            if (serveoUrl == null) {
                System.err.println("No se pudo obtener URL de Serveo");
                return;
            }
            
            System.out.println("✅ Serveo iniciado: " + serveoUrl);
            
            // Paso 3: Esperar a que Serveo esté listo
            if (!esperarServeoListo(serveoUrl)) {
                System.err.println("Serveo no se inició correctamente");
                detenerServeo();
                return;
            }
            
            // Paso 4: Enviar URL via WebSocket
            enviarUrlWebSocket(serveoUrl);
            
            // Mantener el programa ejecutándose
            System.out.println("Presiona Enter para detener...");
            System.in.read();
            
        } catch (Exception e) {
            System.err.println("Error: " + e.getMessage());
            e.printStackTrace();
        } finally {
            desconectarWebSocket();
            detenerServeo();
            WebServer.stopWebServer();
        }
    }
    
    private static boolean conectarWebSocket() {
        try {
            URI serverUri = new URI(SERVER_WS_URL);
            
            cliente = new WebSocketClient(serverUri) {
                @Override
                public void onOpen(ServerHandshake handshake) {
                    System.out.println("✅ Conectado al servidor WebSocket");
                    System.out.println("📊 Código de estado: " + handshake.getHttpStatus());
                }
                
                @Override
                public void onMessage(String message) {
                    System.out.println("📥 Mensaje del servidor: " + message);
                    
                    // Procesar mensajes específicos del servidor
                    if (message.contains("ERROR")) {
                        System.err.println("❌ Error del servidor: " + message);
                    } else if (message.contains("URL recibida correctamente")) {
                        System.out.println("🎉 ¡URL enviada exitosamente al servidor!");
                    }
                }
                
                @Override
                public void onClose(int code, String reason, boolean remote) {
                    System.out.println("❌ Conexión WebSocket cerrada: " + reason);
                    System.out.println("📊 Código: " + code + ", Remoto: " + remote);
                }
                
                @Override
                public void onError(Exception ex) {
                    System.err.println("❌ Error WebSocket: " + ex.getMessage());
                }
            };
            
            // Conectar con timeout
            CompletableFuture<Boolean> conexionFuture = CompletableFuture.supplyAsync(() -> {
                try {
                    cliente.connect();
                    // Esperar hasta que la conexión esté abierta
                    int intentos = 0;
                    while (!cliente.isOpen() && intentos < 30) {
                        Thread.sleep(100);
                        intentos++;
                    }
                    return cliente.isOpen();
                } catch (Exception e) {
                    return false;
                }
            });
            
            return conexionFuture.get(10, TimeUnit.SECONDS);
            
        } catch (URISyntaxException | InterruptedException | ExecutionException | TimeoutException e) {
            System.err.println("Error conectando WebSocket: " + e.getMessage());
            return false;
        }
    }
    
    private static String iniciarServeo() {
        try {
            System.out.println("🚀 Iniciando Serveo...");
            
            int localPort = 2080;
            ProcessBuilder pb = new ProcessBuilder("ssh", "-o", "PubkeyAuthentication=no", "-R",
                    "80:localhost:" + localPort, " nokey@localhost.run");
            
            pb.redirectErrorStream(true);
            serveoProcess = pb.start();
            
            // Leer la salida para capturar la URL
            CompletableFuture<String> urlFuture = leerSalidaServeo();
            
            // Esperar la URL con timeout
            return urlFuture.get(15, TimeUnit.SECONDS);
            
        } catch (TimeoutException e) {
            System.err.println("Timeout: Serveo no respondió en 15 segundos");
            return null;
        } catch (Exception e) {
            System.err.println("Error iniciando Serveo: " + e.getMessage());
            return null;
        }
    }
    
    private static CompletableFuture<String> leerSalidaServeo() {
        return CompletableFuture.supplyAsync(() -> {
            try (BufferedReader reader = new BufferedReader(
                    new InputStreamReader(serveoProcess.getInputStream()))) {
                
                String line;
                while ((line = reader.readLine()) != null) {
                    System.out.println("Serveo: " + line);
                    
                    // Buscar URL en la salida
                    String url = extraerUrlServeo(line);
                    if (url != null) {
                        System.out.println("✅ URL detectada: " + url);
                        return url;
                    }
                    
                    if (line.contains("Forwarding") || line.contains("https://")) {
                        url = extraerUrlServeo(line);
                        if (url != null) return url;
                    }
                }
            } catch (Exception e) {
                System.err.println("Error leyendo salida de Serveo: " + e.getMessage());
            }
            return null;
        });
    }
    
    private static String extraerUrlServeo(String line) {
        if (line.contains("https://")) {
            int start = line.indexOf("https://");
            String sub = line.substring(start);
            int end = sub.indexOf(" ");
            if (end == -1) end = sub.length();
            return sub.substring(0, end).trim();
        }
        return null;
    }
    
    private static boolean esperarServeoListo(String url) {
        try {
            System.out.println("⏳ Verificando que Serveo esté listo...");
            
            for (int i = 0; i < 10; i++) {
                try {
                    java.net.URL serveoUrl = new java.net.URL(url);
                    java.net.HttpURLConnection conn = (java.net.HttpURLConnection) serveoUrl.openConnection();
                    conn.setConnectTimeout(5000);
                    conn.setReadTimeout(5000);
                    conn.setRequestMethod("GET");
                    
                    int responseCode = conn.getResponseCode();
                    System.out.println("✅ Serveo responde con código: " + responseCode);
                    return true;
                    
                } catch (java.net.ConnectException e) {
                    System.out.println("⌛ Serveo aún no responde, reintento " + (i + 1) + "/10");
                    Thread.sleep(2000);
                }
            }
            return false;
            
        } catch (Exception e) {
            System.err.println("Error verificando Serveo: " + e.getMessage());
            return false;
        }
    }
    
    private static void enviarUrlWebSocket(String serveoUrl) {
        if (cliente != null && cliente.isOpen()) {
            String mensaje = "SERVEO_URL:" + serveoUrl;
            cliente.send(mensaje);
            System.out.println("📤 URL enviada via WebSocket: " + serveoUrl);
        } else {
            System.err.println("❌ WebSocket no está conectado, no se puede enviar URL");
        }
    }
    
    private static void desconectarWebSocket() {
        if (cliente != null) {
            System.out.println("🛑 Desconectando WebSocket...");
            cliente.close();
            System.out.println("✅ WebSocket desconectado");
        }
    }
    
    private static void detenerServeo() {
        if (serveoProcess != null && serveoProcess.isAlive()) {
            System.out.println("🛑 Deteniendo Serveo...");
            serveoProcess.destroy();
            try {
                if (!serveoProcess.waitFor(5, TimeUnit.SECONDS)) {
                    serveoProcess.destroyForcibly();
                }
            } catch (InterruptedException e) {
                serveoProcess.destroyForcibly();
            }
            System.out.println("✅ Serveo detenido");
        }
    }
}