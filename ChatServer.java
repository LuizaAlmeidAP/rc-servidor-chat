import java.io.*;
import java.net.*;
import java.nio.*;
import java.nio.channels.*;
import java.nio.charset.*;
import java.util.*;

public class ChatServer {

  //buffer para ler cenas da socket, deixei 16k igual a ficha 5
  static private final ByteBuffer buffer = ByteBuffer.allocate(16384);


  //estruturas para guardar os clientes todos e as salas
  static HashMap<SocketChannel, ClientInfo> clients = new HashMap<>();
  static HashMap<String, ClientInfo> nicks = new HashMap<>();
  static HashMap<String, HashSet<ClientInfo>> rooms = new HashMap<>();



  static class ClientInfo {
    SocketChannel sc;
    int state = 0; //0 init, 1 outside, 2 inside (mais facil c ints q enums)
    String nick = null;
      String room = null;
    ByteArrayOutputStream buf = new ByteArrayOutputStream(); //guardar os bocados ate aparecer um \n
    boolean closed = false;

    ClientInfo(SocketChannel sc){
        this.sc = sc;
    }
  }


  public static void main(String args[]) throws Exception {
    if(args.length < 1) {
      System.out.println("falta meter a porta");
      return;
    }

    // VALIDA O ARGUMENTO DA PORTA PARA EVITAR CRASH AO ARRANCAR
    int port;
    try {
      port = Integer.parseInt(args[0]);
    } catch(NumberFormatException e) {
      System.err.println("porta invalida");
      return;
    }

    try {
      //esta parte e basicamente a da ficha 5
      ServerSocketChannel ssc = ServerSocketChannel.open();
      ssc.configureBlocking(false);

      ServerSocket ss = ssc.socket();
      // PERMITE REINICIAR O SERVIDOR NA MESMA PORTA SEM ERRO DE PORTA OCUPADA
      ss.setReuseAddress(true);
      InetSocketAddress isa = new InetSocketAddress(port);
      ss.bind(isa);

      Selector selector = Selector.open();
      ssc.register(selector, SelectionKey.OP_ACCEPT);

      //System.out.println("a correr na porta " + port);

      while (true) {
        int num = selector.select();
        if(num == 0){
          continue;
        }

        Set<SelectionKey> keys = selector.selectedKeys();
        Iterator<SelectionKey> it = keys.iterator();

        while (it.hasNext()) {
          SelectionKey key = it.next();
          // REMOVE A CHAVE LOGO PARA NAO REPROCESSAR EVENTOS EM CASO DE ERRO
          it.remove();

          // IGNORA CHAVES JA CANCELADAS PARA EVITAR CANCELLEDKEYEXCEPTION
          if (!key.isValid()) {
            continue;
          }

          if (key.isAcceptable()) {
            // USA ACCEPT NON-BLOCKING DO CANAL PARA EVITAR BLOQUEIOS OU EXCECOES
            SocketChannel sc = ssc.accept();
            if (sc == null) {
              continue;
            }
            sc.configureBlocking(false);

            sc.register(selector, SelectionKey.OP_READ);
            clients.put(sc, new ClientInfo(sc));
            //nao posso mandar boas vindas pq o enunciado diz q estraga os testes

          } else if (key.isReadable()) {
              SocketChannel sc = (SocketChannel) key.channel();
              readClient(sc, key);
          }
        }
      }
    } catch (IOException ie) {
      System.err.println(ie);
    }
  }



  static void readClient(SocketChannel sc, SelectionKey key){
    ClientInfo c = clients.get(sc);
    if(c == null || c.closed) return;

    buffer.clear();
    int n = 0;

    try{
      n = sc.read(buffer);
    } catch(IOException e){
      //acho q isto acontece qd o cliente fecha a janela de repente
      disconnect(c, key, false);
      return;
    }

    if(n == -1) {
      //cliente fechou a socket
      disconnect(c, key, false);
      return;
    }
    if(n == 0) return;

    buffer.flip();
    //copiar para o buffer do cliente pq o tcp nao garante q venha uma linha inteira
    while(buffer.hasRemaining()){
      c.buf.write(buffer.get());
    }


    byte[] data = c.buf.toByteArray();
    int start = 0;

    //percorrer os bytes a procura de \n
    for(int i = 0; i < data.length; i++) {
      if(data[i] == '\n'){
        int end = i;

        //se tiver \r antes do \n (tipo windows ou telnet) tirar fora
        if(end > start && data[end - 1] == '\r') {
          end--;
        }

        String line = new String(data, start, end - start, StandardCharsets.UTF_8);
        start = i + 1;

        //System.out.println("debug linha: " + line);
        handleLine(c, key, line);

        //se o cliente fez /bye e mandou mais linhas no mm pacote tem de parar logo
        if(c.closed){
          return;
        }
      }
    }

    //limpar o q ja foi lido e deixar la o resto q ainda nao tem enter (teste do ctrl-d)
    c.buf.reset();
    if(start < data.length){
        c.buf.write(data, start, data.length - start);
    }
  }


  static void handleLine(ClientInfo c, SelectionKey key, String line) {

    //se começar so por uma barra e comando, se tiver duas ou mais ja e msg c escape
    if(line.startsWith("/") && !line.startsWith("//")){

      //extra do /priv, pus antes do split normal pq a msg pode ter varios espacos
      if(line.startsWith("/priv ")) {
        String[] p = line.split(" ", 3);

        //se ainda estiver em init nao tem nick por isso da erro
        if(c.state == 0 || p.length < 3 || p[1].isEmpty() || p[2].isEmpty()){
          sendMsg(c, "ERROR");
          return;
        }

        ClientInfo target = nicks.get(p[1]);
        if(target == null) {
          sendMsg(c, "ERROR");
        } else {
          // ENVIA PRIVATE ANTES DE OK PARA FICAR IGUAL AO SERVIDOR DO PROFESSOR
          sendMsg(target, "PRIVATE " + c.nick + " " + p[2]);
          sendMsg(c, "OK");
        }
        return;
      }

      String[] parts = line.split(" ", -1);
      String cmd = parts[0];


      if(cmd.equals("/nick")) {
        if(parts.length != 2 || parts[1].isEmpty()){
          sendMsg(c, "ERROR");
          return;
        }

        String newNick = parts[1];
        //ver se ja ta ocupado
        if(nicks.containsKey(newNick)) {
          sendMsg(c, "ERROR");
          return;
        }

        String oldNick = c.nick;
        if(oldNick != null){
          nicks.remove(oldNick);
        }
        c.nick = newNick;
        nicks.put(newNick, c);

        if(c.state == 0) {
          c.state = 1; //passa para outside
          sendMsg(c, "OK");
        } else if(c.state == 1){
          sendMsg(c, "OK");
        } else {
          //tava numa sala, avisar os outros do nick novo
          sendMsg(c, "OK");
          broadcast(c.room, "NEWNICK " + oldNick + " " + newNick, c);
        }

      } else if(cmd.equals("/join")){

        // ACEITA ARGUMENTOS EXTRA EM JOIN COMO NO SERVIDOR DO PROFESSOR
        if(c.state == 0 || parts.length < 2 || parts[1].isEmpty()) {
          sendMsg(c, "ERROR");
          return;
        }
        String newRoom = parts[1];

        if(c.state == 1){
          addToRoom(c, newRoom);
          c.state = 2;
          sendMsg(c, "OK");
          broadcast(newRoom, "JOINED " + c.nick, c);
        } else {
          // ENVIA LEFT E JOINED MESMO AO ENTRAR NA MESMA SALA COMO NO SERVIDOR DO PROFESSOR
          String oldRoom = c.room;
          removeFromRoom(c);
          addToRoom(c, newRoom);

          sendMsg(c, "OK");
          broadcast(oldRoom, "LEFT " + c.nick, c);
          broadcast(newRoom, "JOINED " + c.nick, c);
        }


      } else if(cmd.equals("/leave")) {
        // IGNORA ARGUMENTOS EXTRA EM LEAVE COMO NO SERVIDOR DO PROFESSOR
        if(c.state != 2){
          sendMsg(c, "ERROR");
          return;
        }

        String oldRoom = c.room;
        removeFromRoom(c);
        c.state = 1;
        sendMsg(c, "OK");
        broadcast(oldRoom, "LEFT " + c.nick, c);

      } else if(cmd.equals("/bye")){
        // IGNORA ARGUMENTOS EXTRA EM BYE COMO NO SERVIDOR DO PROFESSOR
        disconnect(c, key, true);

      } else {
        //comando q nao existe
        sendMsg(c, "ERROR");
      }


    } else {
      //mensagem normal, so da se tiver inside
      if(c.state != 2){
        sendMsg(c, "ERROR");
        return;
      }

      String text = line;
      if(text.startsWith("//")) {
        //tirar a barra a mais do escape
        text = text.substring(1);
      }

      //null no fim para mandar para todos incluindo o proprio
      broadcast(c.room, "MESSAGE " + c.nick + " " + text, null);
    }
  }



  static void addToRoom(ClientInfo c, String roomName){
    HashSet<ClientInfo> set = rooms.get(roomName);
    if(set == null) {
      //se a sala ainda nao existe cria agora
      set = new HashSet<>();
      rooms.put(roomName, set);
    }
    set.add(c);
    c.room = roomName;
  }

  static void removeFromRoom(ClientInfo c) {
    if(c.room == null) return;

    HashSet<ClientInfo> set = rooms.get(c.room);
    if(set != null){
      set.remove(c);
      if(set.isEmpty()) {
        rooms.remove(c.room); //apagar sala vazia senao fica memoria a toa
      }
    }
    c.room = null;
  }


  //manda msg para toda a gente da sala menos o ignore (se ignore for null vai para todos)
  static void broadcast(String roomName, String msg, ClientInfo ignore){
    HashSet<ClientInfo> set = rooms.get(roomName);
    if(set == null) return;

    // ITERA SOBRE UMA COPIA DA SALA PARA EVITAR CONCURRENTMODIFICATIONEXCEPTION
    for(ClientInfo other : new ArrayList<>(set)) {
      if(ignore != null && other == ignore) continue;
      sendMsg(other, msg);
    }
  }



  static void sendMsg(ClientInfo c, String msg) {
    // EVITA ESCREVER NUMA SOCKET NULA OU JA FECHADA
    if(c == null || c.sc == null || !c.sc.isOpen()) return;
    try{
      ByteBuffer out = ByteBuffer.wrap((msg + "\n").getBytes(StandardCharsets.UTF_8));
      // GARANTE ENVIO COMPLETO EM NIO E EVITA LOOP INFINITO SE A SOCKET ENCHER
      int zeroWrites = 0;
      while(out.hasRemaining()){
        int w = c.sc.write(out);
        if(w == 0) {
          zeroWrites++;
          if(zeroWrites > 1000) break;
          Thread.yield();
        } else {
          zeroWrites = 0;
        }
      }
    } catch(IOException e) {
      //nao faço nada aqui, dps qd tentar ler da socket fecha
    }
  }


  static void disconnect(ClientInfo c, SelectionKey key, boolean sendBye){
    if(c.closed) return;
    c.closed = true;

    if(sendBye){
      sendMsg(c, "BYE");
    }

    //se tava numa sala avisar os outros q saiu
    if(c.state == 2 && c.room != null) {
      String oldRoom = c.room;
      removeFromRoom(c);
      broadcast(oldRoom, "LEFT " + c.nick, c);
    }

    if(c.nick != null){
      nicks.remove(c.nick);
    }
    clients.remove(c.sc);

    // LIMPA O BUFFER DO CLIENTE E PROTEGE O FECHO CONTRA CHAVE NULA
    c.buf.reset();
    try {
      if(key != null) key.cancel();
    } catch(Exception e){
    }
    try {
      c.sc.close();
    } catch(IOException e){
      //ja devia tar fechada
    }
  }

}
