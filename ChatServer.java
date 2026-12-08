import java.io.*;
import java.net.*;
import java.nio.*;
import java.nio.channels.*;
import java.nio.charset.*;
import java.util.*;

public class ChatServer {


  //Buffer utlizado para ler informações da Socket, utilizando 16K seguindo o modelo da ficha 5
  static private final ByteBuffer buffer = ByteBuffer.allocate(16384);



  // Estruturas utilizadas para guardar os clientes e as sals
  static HashMap<SocketChannel, ClientInfo> clients = new HashMap<>();
  static HashMap<String, ClientInfo> nicks = new HashMap<>();
  static HashMap<String, HashSet<ClientInfo>> rooms = new HashMap<>();


  /// Classe utilizada para guardar as informações dos clientes
  static class ClientInfo {
    SocketChannel sc;

    /// Valores possiveis e seus significados
    /// - init: 0
    /// - outside: 1
    /// - inside: 2
    int state = 0;

    String nick = null;
    String room = null;

    // Guarda dados até encontrar um '\n'
    ByteArrayOutputStream buf = new ByteArrayOutputStream();
    boolean closed = false;

    ClientInfo(SocketChannel sc){
        this.sc = sc;
    }
  }


  public static void main(String args[]) throws Exception {
    if(args.length < 1) {
      System.out.println("Não foi colocada a porta, conexão inválida.");
      return;
    }


    //Válida o argumento da porta de forma a evitar problemas posteriores
    int port;
    try {
      port = Integer.parseInt(args[0]);
    } catch(NumberFormatException e) {
      System.err.println("Porta inválida.");
      return;
    }

    try {

      ServerSocketChannel ssc = ServerSocketChannel.open();
      ssc.configureBlocking(false);

      ServerSocket ss = ssc.socket();

      // Permite a reinicialização do servidor na mesma porta, sem erro de porta ocupada
      ss.setReuseAddress(true);
      InetSocketAddress isa = new InetSocketAddress(port);
      ss.bind(isa);

      Selector selector = Selector.open();
      ssc.register(selector, SelectionKey.OP_ACCEPT);



      while (true) {
        int num = selector.select();
        if(num == 0){
          continue;
        }

        Set<SelectionKey> keys = selector.selectedKeys();
        Iterator<SelectionKey> it = keys.iterator();

        while (it.hasNext()) {
          SelectionKey key = it.next();

          // Remove a chave de forma a não reprocessar eventos em caso de erro
          it.remove();


          // Esse "if" serve para ignorar as chaves canceladas de forma a evitar CancelledKeyException
          if (!key.isValid()) {
            continue;
          }

          if (key.isAcceptable()) {

            // Utiliza accept non-blocking do canal para evitar bloqueios ou exceções
            SocketChannel sc = ssc.accept();
            if (sc == null) {
              continue;
            }
            sc.configureBlocking(false);

            sc.register(selector, SelectionKey.OP_READ);
            clients.put(sc, new ClientInfo(sc));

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



  /// Metódo utilizado para ler o cliente do canal indicado.
  static void readClient(SocketChannel sc, SelectionKey key){
    ClientInfo c = clients.get(sc);
    if(c == null || c.closed) return;

    buffer.clear();
    int n = 0;

    try{
      n = sc.read(buffer);
    } catch(IOException e){

      // Caso o cliente feche a janela de Chat de repente, o cliente deve ser desconectado do servidor
      disconnect(c, key, false);
      return;
    }

    if(n == -1) {

      // O cliente fechou a socket e deve ser desconectado
      disconnect(c, key, false);
      return;
    }
    if(n == 0) return;

    buffer.flip();
    //Copia o buffer do cliente, pois o TCP não garante que venha uma linha inteira
    while(buffer.hasRemaining()){
      c.buf.write(buffer.get());
    }


    byte[] data = c.buf.toByteArray();
    int start = 0;


    //Percorre os bytes á procura de '\n'
    for(int i = 0; i < data.length; i++) {
      if(data[i] == '\n'){
        int end = i;


        //Caso tiver um '\r' antes do '\n', como no windows ou telnet, retirar-lo.
        if(end > start && data[end - 1] == '\r') {
          end--;
        }

        String line = new String(data, start, end - start, StandardCharsets.UTF_8);
        start = i + 1;


        handleLine(c, key, line);


        //Caso o cliente enviou "/bye" e acrecentou mais linhas no pacote, tem de ser fechado
        if(c.closed){
          return;
        }
      }
    }


    //Limpar o que foi lido e deixar o resto que ainda não tem enter (teste do ctrl-d
    c.buf.reset();
    if(start < data.length){
        c.buf.write(data, start, data.length - start);
    }
  }

/// Método utilizado para lidar com a linha recebida do cliente e tomar decições com base nelas.
  static void handleLine(ClientInfo c, SelectionKey key, String line) {


    //Se começar só com uma '/' + comando, e não for "//" (mensagem com escape)
    if(line.startsWith("/") && !line.startsWith("//")){


      //Extra do /priv, está antes do split porque a mensagem pode ter vários espaços
      if(line.startsWith("/priv ")) {
        String[] p = line.split(" ", 3);


        // Se ainda estiver em init e não tem nick, deve devolver ERROR
        if(c.state == 0 || p.length < 3 || p[1].isEmpty() || p[2].isEmpty()){
          sendMsg(c, "ERROR");
          return;
        }

        ClientInfo target = nicks.get(p[1]);
        if(target == null) {
          sendMsg(c, "ERROR");
        } else {

          // Envia PRIVATE antes de OK, de forma a seguir o modelo do servidor do professor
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

        // Ver se o nick já esta ocupado por um utilizador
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
          c.state = 1;//Mudar o state para outside
          sendMsg(c, "OK");
        } else if(c.state == 1){
          sendMsg(c, "OK");
        } else {

          //O Cliente estava em uma sala, os outros clientes da sala devem ser avisados da mudança de nick
          sendMsg(c, "OK");
          broadcast(c.room, "NEWNICK " + oldNick + " " + newNick, c);
        }

      } else if(cmd.equals("/join")){


        // Aceita argumentos extra em JOIN como no servidor do professor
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

          // Eniva LEFT e JOINED mesmo ao entrar na mesma sala, como no modelo do professor
          String oldRoom = c.room;
          removeFromRoom(c);
          addToRoom(c, newRoom);

          sendMsg(c, "OK");
          broadcast(oldRoom, "LEFT " + c.nick, c);
          broadcast(newRoom, "JOINED " + c.nick, c);
        }


      } else if(cmd.equals("/leave")) {

        // Ignora argumentos extra em LEAVE como no servidor do professor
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

        // Ignora argumentos extra em BYE como no servidor do professor
        disconnect(c, key, true);

      } else {
        //Caso receba um comando inexistente
        sendMsg(c, "ERROR");
      }


    } else {
      // so deixa mandar mensagem se ja estiver numa sala (estado inside)
      if(c.state != 2){
        sendMsg(c, "ERROR");
        return;
      }

      String text = line;
      if(text.startsWith("//")) {
        //Retira a barra extra do escape
        text = text.substring(1);
      }

      // passa null no ignore pq quem escreveu tambem tem de receber a mensagem
      broadcast(c.room, "MESSAGE " + c.nick + " " + text, null);
    }
  }



  ///  Método utilizado para adicionar Cliente a sala desejada.
  static void addToRoom(ClientInfo c, String roomName){
    HashSet<ClientInfo> set = rooms.get(roomName);
    if(set == null) {

      // Caso a sala não exista, uma sala com esse nome será criada
      set = new HashSet<>();
      rooms.put(roomName, set);
    }
    set.add(c);
    c.room = roomName;
  }

  ///  Método utilizado para retirar um Cliente da sala que ele está.
  static void removeFromRoom(ClientInfo c) {
    if(c.room == null) return;

    HashSet<ClientInfo> set = rooms.get(c.room);
    if(set != null){
      set.remove(c);
      if(set.isEmpty()) {
        // Se a sala ficar vazia, ela é apagada da mémoria
        rooms.remove(c.room);
      }
    }
    c.room = null;
  }



  /// Método para enviar a mesma mensagem a todos os clientes da sala, menos o ignore (caso exista)
  static void broadcast(String roomName, String msg, ClientInfo ignore){
    HashSet<ClientInfo> set = rooms.get(roomName);
    if(set == null) return;


    // Itera sobre uma copia da sala de forma a evitar ConcurrentModificationException
    for(ClientInfo other : new ArrayList<>(set)) {
      if(ignore != null && other == ignore) continue;
      sendMsg(other, msg);
    }
  }



  /// Método utilizado para enviar mensagem.
  static void sendMsg(ClientInfo c, String msg) {

    // Esse "if" serve para evitar escrita em uma Socket nula ou fechada
    if(c == null || c.sc == null || !c.sc.isOpen()) return;
    try{
      ByteBuffer out = ByteBuffer.wrap((msg + "\n").getBytes(StandardCharsets.UTF_8));
      // Garante envio completo em NIO e evita loop infinito caso a socket se encher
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
      // se falhar a escrever nao fecha ja, na proxima leitura trata da desconexao
    }
  }


  ///  Método utilizado para desconectar o Cliente do servidor
  static void disconnect(ClientInfo c, SelectionKey key, boolean sendBye){
    if(c.closed) return;
    c.closed = true;

    if(sendBye){
      sendMsg(c, "BYE");
    }


    // Esse "if" serve para o caso do Cliente estar em uma sala, os outros utilizadores devem ser avisados que o Cliente saiu
    if(c.state == 2 && c.room != null) {
      String oldRoom = c.room;
      removeFromRoom(c);
      broadcast(oldRoom, "LEFT " + c.nick, c);
    }

    if(c.nick != null){
      nicks.remove(c.nick);
    }
    clients.remove(c.sc);


    // Limpa o buffer do Cliente e protege o fechamento contra chave nula
    c.buf.reset();
    try {
      if(key != null) key.cancel();
    } catch(Exception e){
    }
    try {
      c.sc.close();
    } catch(IOException e){
      // ignora erro caso a socket ja tenha sido fechada antes
    }
  }

}
