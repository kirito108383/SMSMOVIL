package com.example.server

import android.util.Log
import com.example.data.SmsMessage
import com.example.data.SmsRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStream
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.util.Collections
import java.util.concurrent.Executors

class SmsHttpServer(private val repository: SmsRepository) {
    private var serverSocket: ServerSocket? = null
    private val executor = Executors.newFixedThreadPool(4)
    var isRunning = false
        private set

    var serverPort = 8080
        private set

    fun start(): String? {
        if (isRunning) return getAccessUrl()
        var port = 8080
        val maxPort = 8100
        while (port <= maxPort) {
            try {
                serverSocket = ServerSocket(port)
                serverPort = port
                isRunning = true
                Log.d("SmsHttpServer", "Server started on port $serverPort")
                
                // Start Accept Loop Thread
                Thread {
                    try {
                        while (isRunning && serverSocket != null) {
                            val socket = serverSocket?.accept() ?: break
                            executor.submit {
                                handleClient(socket)
                            }
                        }
                    } catch (e: Exception) {
                        Log.d("SmsHttpServer", "Accept loop terminated: ${e.message}")
                    }
                }.start()
                
                return getAccessUrl()
            } catch (e: Exception) {
                Log.d("SmsHttpServer", "Port $port already in use, trying next...")
                port++
            }
        }
        Log.e("SmsHttpServer", "Failed to find any available port to start server")
        return null
    }

    fun stop() {
        if (!isRunning) return
        try {
            isRunning = false
            serverSocket?.close()
            serverSocket = null
            Log.d("SmsHttpServer", "Server stopped")
        } catch (e: Exception) {
            Log.e("SmsHttpServer", "Failed to stop server: ${e.message}", e)
        }
    }

    fun getAccessUrl(): String {
        return "http://${getLocalIpAddress()}:$serverPort"
    }

    fun getLocalIpAddress(): String {
        try {
            val interfaces = Collections.list(NetworkInterface.getNetworkInterfaces())
            // Try to find wlan0 first
            for (networkInterface in interfaces) {
                if (networkInterface.name.contains("wlan") || networkInterface.name.contains("p2p")) {
                    val addresses = Collections.list(networkInterface.inetAddresses)
                    for (address in addresses) {
                        if (!address.isLoopbackAddress && address is java.net.Inet4Address) {
                            return address.hostAddress ?: ""
                        }
                    }
                }
            }
            // Fallback to any non-loopback IPv4
            for (networkInterface in interfaces) {
                val addresses = Collections.list(networkInterface.inetAddresses)
                for (address in addresses) {
                    if (!address.isLoopbackAddress && address is java.net.Inet4Address) {
                        return address.hostAddress ?: ""
                    }
                }
            }
        } catch (e: Exception) {
            Log.e("SmsHttpServer", "Error getting IP", e)
        }
        return "127.0.0.1"
    }

    private fun handleClient(socket: Socket) {
        try {
            val reader = BufferedReader(InputStreamReader(socket.getInputStream(), Charsets.UTF_8))
            val firstLine = reader.readLine() ?: return
            
            val parts = firstLine.split(" ")
            if (parts.size < 2) {
                sendErrorResponse(socket, 400, "Bad Request")
                return
            }
            
            val method = parts[0]
            val path = parts[1].split("?")[0]
            
            if (method != "GET") {
                sendErrorResponse(socket, 405, "Method Not Allowed")
                return
            }

            when (path) {
                "/" -> handleDashboard(socket)
                "/api/sms" -> handleApiSms(socket)
                "/api/status" -> handleApiStatus(socket)
                else -> sendErrorResponse(socket, 404, "Not Found")
            }
        } catch (e: Exception) {
            Log.e("SmsHttpServer", "Error handling client: ${e.message}", e)
        } finally {
            try {
                socket.close()
            } catch (e: Exception) {
                // Ignore
            }
        }
    }

    private fun sendErrorResponse(socket: Socket, statusCode: Int, statusText: String) {
        try {
            val out = socket.getOutputStream()
            val response = "HTTP/1.1 $statusCode $statusText\r\nContent-Length: 0\r\nConnection: close\r\n\r\n"
            out.write(response.toByteArray(Charsets.UTF_8))
            out.flush()
        } catch (e: Exception) {
            Log.e("SmsHttpServer", "Error sending error response", e)
        }
    }

    private fun handleDashboard(socket: Socket) {
        try {
            val html = getDashboardHtml()
            val responseBytes = html.toByteArray(Charsets.UTF_8)
            val out = socket.getOutputStream()
            val headers = "HTTP/1.1 200 OK\r\nContent-Type: text/html; charset=UTF-8\r\nContent-Length: ${responseBytes.size}\r\nConnection: close\r\n\r\n"
            out.write(headers.toByteArray(Charsets.UTF_8))
            out.write(responseBytes)
            out.flush()
        } catch (e: Exception) {
            Log.e("SmsHttpServer", "Error sending dashboard response", e)
        }
    }

    private fun handleApiSms(socket: Socket) {
        try {
            val list = runBlocking { repository.allMessages.first() }
            val jsonBuilder = StringBuilder()
            jsonBuilder.append("[")
            list.forEachIndexed { index, sms ->
                jsonBuilder.append("{")
                jsonBuilder.append("\"id\":${sms.id},")
                jsonBuilder.append("\"sender\":\"${escapeJson(sms.sender)}\",")
                jsonBuilder.append("\"body\":\"${escapeJson(sms.body)}\",")
                jsonBuilder.append("\"serviceName\":\"${escapeJson(sms.serviceName)}\",")
                jsonBuilder.append("\"extractedCode\":\"${escapeJson(sms.extractedCode)}\",")
                jsonBuilder.append("\"timestamp\":${sms.timestamp},")
                jsonBuilder.append("\"formattedTime\":\"${sms.formattedTime}\",")
                jsonBuilder.append("\"formattedDate\":\"${sms.formattedDate}\"")
                jsonBuilder.append("}")
                if (index < list.size - 1) jsonBuilder.append(",")
            }
            jsonBuilder.append("]")

            val responseBytes = jsonBuilder.toString().toByteArray(Charsets.UTF_8)
            val out = socket.getOutputStream()
            val headers = "HTTP/1.1 200 OK\r\nContent-Type: application/json; charset=UTF-8\r\nAccess-Control-Allow-Origin: *\r\nContent-Length: ${responseBytes.size}\r\nConnection: close\r\n\r\n"
            out.write(headers.toByteArray(Charsets.UTF_8))
            out.write(responseBytes)
            out.flush()
        } catch (e: Exception) {
            Log.e("SmsHttpServer", "Error sending api sms response", e)
        }
    }

    private fun handleApiStatus(socket: Socket) {
        try {
            val ip = getLocalIpAddress()
            val port = serverPort
            val responseText = "{\"status\":\"running\",\"ip\":\"$ip\",\"port\":$port,\"access_url\":\"http://$ip:$port\"}"
            val responseBytes = responseText.toByteArray(Charsets.UTF_8)
            val out = socket.getOutputStream()
            val headers = "HTTP/1.1 200 OK\r\nContent-Type: application/json; charset=UTF-8\r\nAccess-Control-Allow-Origin: *\r\nContent-Length: ${responseBytes.size}\r\nConnection: close\r\n\r\n"
            out.write(headers.toByteArray(Charsets.UTF_8))
            out.write(responseBytes)
            out.flush()
        } catch (e: Exception) {
            Log.e("SmsHttpServer", "Error sending api status response", e)
        }
    }

    private fun escapeJson(str: String): String {
        return str.replace("\\", "\\\\")
            .replace("\"", "\\\"")
            .replace("\n", "\\n")
            .replace("\r", "\\r")
            .replace("\t", "\\t")
    }

    private fun getDashboardHtml(): String {
        val htmlTemplate = """
            <!doctype html>
            <html lang="es">
              <head>
                <meta charset="UTF-8" />
                <meta name="viewport" content="width=device-width, initial-scale=1.0" />
                <title>SyncSMS - Panel de PC</title>
                <script src="https://cdn.tailwindcss.com"></script>
                <link href="https://fonts.googleapis.com/css2?family=Material+Symbols+Outlined:opsz,wght,FILL,GRAD@20..48,100..700,0..1,-50..200" rel="stylesheet" />
                <style>
                  body {
                    background-color: #FEF7FF;
                    color: #1D1B20;
                    font-family: system-ui, -apple-system, sans-serif;
                  }
                  .mono-code {
                    font-family: ui-monospace, SFMono-Regular, Menlo, Monaco, Consolas, monospace;
                  }
                </style>
              </head>
              <body class="min-h-screen flex flex-col">
                
                <!-- Top Ribbon Header -->
                <header class="flex items-center justify-between px-8 h-20 bg-white/50 backdrop-blur-md border-b border-[#CAC4D0]/30 sticky top-0 z-50">
                  <div class="flex items-center gap-3">
                    <div class="w-10 h-10 flex items-center justify-center rounded-2xl bg-[#6750A4] text-white">
                      <span class="material-symbols-outlined text-xl">sync</span>
                    </div>
                    <div>
                      <h1 class="text-xl font-bold tracking-tight text-[#1D1B20]">SyncSMS PC</h1>
                      <p class="text-[11px] text-[#49454F]">Panel de Recepción de Códigos Secundario</p>
                    </div>
                  </div>
                  <div class="flex items-center gap-4">
                    <div class="flex items-center gap-2 bg-[#E8DEF8] px-4 py-2 rounded-full text-[#1D192B] text-xs font-semibold shadow-sm">
                      <span class="w-2.5 h-2.5 rounded-full bg-green-500 animate-pulse"></span>
                      Estudiante Conectado
                    </div>
                  </div>
                </header>

                <!-- Main Container: Max Width for desktop readability -->
                <main class="flex-1 max-w-6xl w-full mx-auto px-6 py-8 flex flex-col gap-6">
                  
                  <!-- Top Info Bento: Welcome & Status -->
                  <section class="grid grid-cols-1 md:grid-cols-3 gap-4">
                    
                    <!-- Connection Status Bento (Primary Accent) -->
                    <div class="md:col-span-2 bg-[#D0BCFF] rounded-3xl p-6 flex flex-col justify-between h-44 shadow-sm relative overflow-hidden">
                      <div class="absolute -right-10 -bottom-10 w-40 h-40 rounded-full bg-white/10 blur-xl"></div>
                      <div class="flex justify-between items-start">
                        <span class="bg-white/30 px-3 py-1 rounded-full text-[10px] font-bold uppercase tracking-wider text-[#21005D]">
                          Conexión Directa
                        </span>
                        <span class="material-symbols-outlined text-[#21005D]/60 text-3xl">desktop_windows</span>
                      </div>
                      <div>
                        <p class="text-[#21005D] text-3xl font-extrabold leading-tight">Canal Seguro Activo</p>
                        <p class="text-[#21005D]/75 text-sm mt-1">Sincronizando la SIM card de tu teléfono directamente a tu PC en tiempo real.</p>
                      </div>
                    </div>

                    <!-- Stats Bento (Secondary Surface) -->
                    <div class="bg-[#EADDFF] rounded-3xl p-6 flex flex-col justify-between h-44 shadow-sm">
                      <div class="flex justify-between items-start">
                        <span class="bg-[#21005D]/10 px-3 py-1 rounded-full text-[10px] font-bold uppercase tracking-wider text-[#21005D]">
                          Métricas
                        </span>
                        <span class="material-symbols-outlined text-[#21005D] text-2xl">sms</span>
                      </div>
                      <div>
                        <p id="total-messages-count" class="text-[#1D1B20] text-4xl font-black leading-none">0</p>
                        <p class="text-[#49454F] text-xs mt-1">Mensajes de verificación recibidos hoy</p>
                      </div>
                    </div>

                  </section>

                  <!-- Filter and Search Area -->
                  <div class="flex flex-col sm:flex-row gap-3 justify-between items-center bg-white border border-[#CAC4D0]/30 p-4 rounded-2xl shadow-sm">
                    <div class="relative w-full sm:w-80">
                      <span class="material-symbols-outlined absolute left-3 top-2.5 text-[#49454F] text-xl">search</span>
                      <input type="text" id="search-input" placeholder="Buscar por aplicación o número..." 
                        class="w-full bg-[#F3EDF7] border-none text-[#1D1B20] text-sm pl-10 pr-4 py-2.5 rounded-xl outline-none focus:ring-2 focus:ring-[#6750A4]/50 transition-all" />
                    </div>
                    <div class="flex gap-2 w-full sm:w-auto">
                      <button id="btn-refresh" class="flex-1 sm:flex-initial flex items-center justify-center gap-2 bg-[#E8DEF8] text-[#1D192B] px-4 py-2.5 rounded-xl text-xs font-bold hover:bg-[#E8DEF8]/80 transition-colors">
                        <span id="sync-icon" class="material-symbols-outlined text-sm animate-spin">sync</span>
                        Actualizar Ahora
                      </button>
                    </div>
                  </div>

                  <!-- Grid Grid Bento layout of code packages -->
                  <div class="flex flex-col gap-4">
                    <h2 class="text-sm font-semibold tracking-wider text-[#49454F] uppercase px-1">Mensajes Recientes en la SIM</h2>
                    
                    <div id="sms-deck" class="grid grid-cols-1 md:grid-cols-2 lg:grid-cols-3 gap-4">
                      <!-- Loader placeholder -->
                      <div class="col-span-full py-20 flex flex-col items-center justify-center text-[#49454F] opacity-75">
                        <span class="material-symbols-outlined text-5xl animate-spin text-[#6750A4]">sync</span>
                        <p class="mt-4 font-semibold text-sm">Esperando mensajes entrantes...</p>
                      </div>
                    </div>
                  </div>

                </main>

                <footer class="py-6 border-t border-[#CAC4D0]/20 text-center text-xs text-[#49454F]">
                  <p>&copy; 2026 SyncSMS. Diseñado para estudiantes. No requiere internet, seguro y local.</p>
                </footer>

                <!-- Notification Toast -->
                <div id="toast" class="fixed bottom-6 right-6 bg-[#21005D] text-white px-5 py-3 rounded-2xl shadow-lg flex items-center gap-2 transform translate-y-24 opacity-0 transition-all duration-300 z-50">
                  <span class="material-symbols-outlined text-green-400">check_circle</span>
                  <span id="toast-message" class="text-xs font-semibold">Código copiado al portapapeles!</span>
                </div>

                <!-- Client JS code -->
                <script>
                  const smsDeck = document.getElementById('sms-deck');
                  const totalCountBadge = document.getElementById('total-messages-count');
                  const searchInput = document.getElementById('search-input');
                  const btnRefresh = document.getElementById('btn-refresh');
                  const syncIcon = document.getElementById('sync-icon');
                  const toast = document.getElementById('toast');
                  const toastMessage = document.getElementById('toast-message');

                  let messages = [];

                  async function fetchSms() {
                    syncIcon.classList.add('animate-spin');
                    try {
                      const res = await fetch('/api/sms');
                      if (res.ok) {
                        messages = await res.json();
                        renderSms();
                      }
                    } catch (err) {
                      console.error("Error fetching SMS data: ", err);
                    } finally {
                      setTimeout(() => {
                        syncIcon.classList.remove('animate-spin');
                      }, 500);
                    }
                  }

                  function showToast(text, isError = false) {
                    toastMessage.textContent = text;
                    if (isError) {
                      toast.querySelector('span').textContent = 'error';
                      toast.querySelector('span').className = 'material-symbols-outlined text-red-400';
                    } else {
                      toast.querySelector('span').textContent = 'check_circle';
                      toast.querySelector('span').className = 'material-symbols-outlined text-green-400';
                    }
                    toast.classList.remove('translate-y-24', 'opacity-0');
                    setTimeout(() => {
                      toast.classList.add('translate-y-24', 'opacity-0');
                    }, 2500);
                  }

                  function copyToClipboard(text) {
                    navigator.clipboard.writeText(text).then(() => {
                      showToast('¡Código de verificación copiado al portapapeles!');
                    }).catch(() => {
                      showToast('Error al copiar', true);
                    });
                  }

                  function renderSms() {
                    const query = searchInput.value.toLowerCase().trim();
                    const filtered = messages.filter(sms => {
                      return sms.serviceName.toLowerCase().includes(query) || 
                             sms.sender.toLowerCase().includes(query) ||
                             sms.body.toLowerCase().includes(query);
                    });

                    totalCountBadge.textContent = messages.length;

                    if (filtered.length === 0) {
                      smsDeck.innerHTML = `
                        <div class="col-span-full py-16 bg-white border border-[#CAC4D0]/30 rounded-3xl flex flex-col items-center justify-center text-[#49454F] text-center px-4">
                          <span class="material-symbols-outlined text-4xl text-[#6750A4]/60 mb-2 font-light">sms_failed</span>
                          <p class="font-bold text-sm">No se encontraron mensajes</p>
                          <p class="text-xs text-[#49454F]/70 mt-1 max-w-sm">
                            ` + (query ? 'Prueba con otra búsqueda' : 'Aún no han llegado códigos de verificación a tu SIM card.') + `
                          </p>
                        </div>
                      `;
                      return;
                    }

                    smsDeck.innerHTML = filtered.map(sms => {
                      const hasCode = sms.extractedCode && sms.extractedCode.trim().length > 0;
                      const badgeColor = getServiceColorClass(sms.serviceName);

                      return `
                        <div class="bg-white rounded-[28px] p-5 flex flex-col gap-3 border border-[#CAC4D0]/40 shadow-sm hover:shadow-md active:scale-[0.99] transition-all relative overflow-hidden group">
                          <div class="flex justify-between items-center">
                            <span class="text-xs font-extrabold px-3 py-1 rounded-full uppercase tracking-wider ` + badgeColor + `">
                              ` + sms.serviceName + `
                            </span>
                            <span class="text-[10px] text-[#49454F] font-bold">
                              ` + sms.formattedTime + ` - ` + sms.formattedDate + `
                            </span>
                          </div>
                          <div class="flex-1 flex flex-col justify-between">
                            <div class="mb-3">
                              ` + (hasCode ? `
                                <p class="text-xs text-[#49454F] font-medium">Código Extraído:</p>
                                <p class="text-2xl mono-code tracking-wider font-extrabold text-[#1D1B20] mt-1 selection:bg-[#D0BCFF]">
                                  ` + sms.extractedCode + `
                                </p>
                              ` : `
                                <p class="text-sm font-medium text-[#1D1B20] italic">Texto Completo:</p>
                                <p class="text-xs text-[#49454F] mt-1">` + sms.body + `</p>
                              `) + `
                            </div>
                            <div class="flex items-center justify-between border-t border-[#CAC4D0]/10 pt-3 mt-1">
                              <div class="text-[11px] text-[#49454F]">
                                <span class="block">De: <span class="font-bold">` + sms.sender + `</span></span>
                              </div>
                              ` + (hasCode ? `
                                <button onclick="copyToClipboard('` + sms.extractedCode.replace(/'/g, "\\'") + `')" 
                                  class="bg-[#F3EDF7] text-[#6750A4] font-bold p-2.5 rounded-xl hover:bg-[#6750A4] hover:text-white transition-all flex items-center gap-1 text-xs">
                                  <span class="material-symbols-outlined text-sm">content_copy</span>
                                  Copiar
                                </button>
                              ` : `
                                <button onclick="showFullSms('` + sms.sender + `', '` + sms.body.replace(/'/g, "\\'") + `', '` + sms.formattedTime + `')" 
                                  class="text-[#6750A4] hover:underline text-xs flex items-center gap-1 font-bold">
                                  <span class="material-symbols-outlined text-sm font-light">visibility</span>
                                  Ver Mensaje
                                </button>
                              `) + `
                            </div>
                          </div>
                        </div>
                      `;
                    }).join('');
                  }

                  function getServiceColorClass(name) {
                    const clean = name.toLowerCase();
                    if (clean.includes('github')) return 'bg-neutral-900 text-white';
                    if (clean.includes('google') || clean.includes('gmail')) return 'bg-red-100 text-red-800';
                    if (clean.includes('facebook')) return 'bg-blue-100 text-blue-800';
                    if (clean.includes('openai') || clean.includes('chatgpt')) return 'bg-emerald-100 text-emerald-800';
                    if (clean.includes('whatsapp')) return 'bg-green-100 text-green-800';
                    if (clean.includes('discord')) return 'bg-indigo-100 text-indigo-800';
                    if (clean.includes('steam')) return 'bg-slate-700 text-white';
                    if (clean.includes('banco')) return 'bg-yellow-100 text-yellow-800';
                    return 'bg-[#F3EDF7] text-[#6750A4]';
                  }

                  function showFullSms(sender, body, time) {
                    alert("Mensaje Completo de: " + sender + "\n\n" + body);
                  }

                  // Event listeners
                  searchInput.addEventListener('input', renderSms);
                  btnRefresh.addEventListener('click', fetchSms);

                  // Initial and intervals
                  fetchSms();
                  setInterval(fetchSms, 2500); // Poll every 2.5 seconds
                </script>
              </body>
            </html>
        """.trimIndent()
        return htmlTemplate
    }
}
