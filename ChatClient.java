import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.awt.*;
import java.awt.event.*;
import javax.swing.*;


public class ChatClient {

    // Variáveis relacionadas com a interface gráfica --- * NÃO MODIFICAR *
    JFrame frame = new JFrame("Chat Client");
    private JTextField chatBox = new JTextField();
    private JTextArea chatArea = new JTextArea();
    // --- Fim das variáveis relacionadas coma interface gráfica

    // Se for necessário adicionar variáveis ao objecto ChatClient, devem
    // ser colocadas aqui
    private Socket socket;
    private BufferedReader in;
    private BufferedWriter out;
    /// Atributo utilizado para sinalizar que ligação terminou e impedir escrita
    private volatile boolean closed = false;


    /// Método a usar para acrescentar uma string à caixa de texto
    // * NÃO MODIFICAR *
    public void printMessage(final String message) {
        chatArea.append(message);
    }


    /// Construtor:
    /// - Incializa a interface gráfica como indicado no código base
    /// - Abre a ligação TCP
    /// - Configura a ligação para leitura e escrita, utilizando UTF-8 para suportar acentos presentes na lingua portuguesa
    public ChatClient(String server, int port) throws IOException {


        // Inicialização da interface gráfica --- * NÃO MODIFICAR *
        frame.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        JPanel panel = new JPanel();
        panel.setLayout(new BorderLayout());
        panel.add(chatBox);
        frame.setLayout(new BorderLayout());
        frame.add(panel, BorderLayout.SOUTH);
        frame.add(new JScrollPane(chatArea), BorderLayout.CENTER);
        frame.setSize(500, 300);
        frame.setVisible(true);
        chatArea.setEditable(false);
        chatBox.setEditable(true);
        chatBox.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                try {
                    newMessage(chatBox.getText());
                } catch (IOException ex) {
                } finally {
                    chatBox.setText("");
                }
            }
        });
        frame.addWindowListener(new WindowAdapter() {
            public void windowOpened(WindowEvent e) {
                chatBox.requestFocusInWindow();
            }
        });
        // --- Fim da inicialização da interface gráfica

        // Se for necessário adicionar código de inicialização ao
        // construtor, deve ser colocado aqui
        socket = new Socket(server, port);
        in = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
        out = new BufferedWriter(new OutputStreamWriter(socket.getOutputStream(), StandardCharsets.UTF_8));

    }


    /// Método invocado sempre que o utilizador insere uma mensagem
    /// na caixa de entrada
    public void newMessage(String message) throws IOException {

        // Esse if serve para ignorar o envio, caso a Socket ainda não se ligou ou já fechou
        if (out == null || closed || socket == null || socket.isClosed()) {
            return;
        }

        // Retira quebra de linha de forma a não prejudicar o protocolo
        message = message.replace("\r", "").replace("\n", "");

        String comando = message.split(" ", 2)[0];

        // Esse switch serve para lidar com o escape caso a mensagem comece com "/" e o diferenciar de um comando pré definido.
        switch (comando) {
            case "/priv":
            case "/nick":
            case "/join":
            case "/leave":
            case "/bye": {
                break;
            }
            default: {
                if (message.startsWith("/")) {
                    message = "/" + message;
                }
                break;
            }
        }

        // Sincroniza a escrita na socket e a envia com o flush
        synchronized (out) {
            out.write(message + "\n");
            out.flush();
        }
    }


    /// Método principal do objecto
    public void run() throws IOException {

        /// Variável utilizada para controlar se ocorreu uma queda inesperada do servidor ou foi uma saída normal com BYE
        boolean gotBye = false;

        try {
            String line;
            while ((line = in.readLine()) != null) {

                final String message = formatMessage(line);

                // Atualiza a área de Chat na thread do swing para evitar conflitos
                SwingUtilities.invokeLater(new Runnable() {
                    @Override
                    public void run() {
                        printMessage(message + "\n");
                    }
                });

                //Ligação terminada
                if (line.equals("BYE")) {
                    gotBye = true;
                    break;
                }

            }

            // Serve para avisar o utilizador caso o servidor fechar a ligação sem enviar BYE
            if (!gotBye) {
                SwingUtilities.invokeLater(new Runnable() {
                    @Override
                    public void run() {
                        printMessage("Ligação terminada pelo servidor.\n");
                    }
                });
            }
        } catch (IOException ex) {


            // Serve para mostrar mensagem de erro na thread do swing caso a ligação cair
            SwingUtilities.invokeLater(new Runnable() {
                @Override
                public void run() {
                    printMessage("Ligação desconectada com o servidor.\n");
                }
            });
        } finally {

            // Marca como fechada, bloqueia a caixa na thread so swing e fecha a socket
            closed = true;
            SwingUtilities.invokeLater(new Runnable() {
                @Override
                public void run() {
                    chatBox.setEditable(false);
                }
            });
            if (socket != null && !socket.isClosed()) {
                try {
                    socket.close();
                } catch (IOException ignored) {
                }
            }
        }
    }

    /// Metódo utlizado para formatar a mensagem de acordo com a resposta do servidor
    public String formatMessage(String line) {

        // Esse "if" serve para evitar error devido a linhas nulas que podem levar a NullPointException
        if (line == null) {
            return "";
        }
        String comandoServidor = line.split(" ", 2)[0];
        switch (comandoServidor) {
            case "OK": {
                return "OK";
            }
            case "ERROR": {
                return "ERROR";
            }
            case "BYE": {
                return "BYE";
            }
            case "MESSAGE": {
                String[] dividida = line.split(" ", 3);
                if (messageIncomplete(dividida, 3)) return line;
                String name = dividida[1];
                String message = dividida[2];
                return name + ": " + message;
            }
            case "NEWNICK": {
                String[] dividida = line.split(" ", 3);
                if (messageIncomplete(dividida, 3)) return line;
                String nick = dividida[1];
                String newNick = dividida[2];
                return nick + " mudou de nome para " + newNick;
            }
            case "JOINED": {
                String[] dividida = line.split(" ", 2);
                if (messageIncomplete(dividida, 2)) return line;
                String name = dividida[1];
                return name + " entrou.";
            }
            case "LEFT": {
                String[] dividida = line.split(" ", 2);
                if (messageIncomplete(dividida, 2)) return line;
                String name = dividida[1];
                return name + " saiu.";
            }
            case "PRIVATE": {
                String[] dividida = line.split(" ", 3);
                if (messageIncomplete(dividida, 3)) return line;
                String name = dividida[1];
                String message = dividida[2];
                return "Mensagem privada de " + name + ": " + message;
            }
            default: {
                return line;
            }
        }
    }

    /// Método serve para proteger o código em caso de mensagens incompletas que podem levar a ArrayIndexOutOfBoundsException
    /// Recebe: um array de String e um limitador.
    /// Devolve um booleano
    public boolean messageIncomplete (String [] dividida, int limit){
        return dividida.length < limit;
    }


    /// Instancia o ChatClient e arranca-o invocando o seu método run()
    // * NÃO MODIFICAR *
    public static void main(String[] args) throws IOException {
        ChatClient client = new ChatClient(args[0], Integer.parseInt(args[1]));
        client.run();
    }

}
