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
    // SINALIZA QUE A LIGACAO FECHOU PARA IMPEDIR NOVAS ESCRITAS
    private volatile boolean closed = false;


    // Método a usar para acrescentar uma string à caixa de texto
    // * NÃO MODIFICAR *
    public void printMessage(final String message) {
        chatArea.append(message);
    }


    // Construtor
    public ChatClient(String server, int port) throws IOException {

        // RECOLOCADO NO CONSTRUTOR PARA RESPEITAR A REGRA NAO MODIFICAR DO ESQUELETO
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
        // ABRE LIGACAO TCP E CONFIGURA LEITURA E ESCRITA EM UTF-8 PARA SUPORTAR ACENTOS
        socket = new Socket(server, port);
        in = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
        out = new BufferedWriter(new OutputStreamWriter(socket.getOutputStream(), StandardCharsets.UTF_8));

    }


    // Método invocado sempre que o utilizador insere uma mensagem
    // na caixa de entrada
    public void newMessage(String message) throws IOException {
        // IGNORA ENVIO SE A SOCKET AINDA NAO LIGOU OU JA FECHOU
        if (out == null || closed || socket == null || socket.isClosed()) {
            return;
        }
        // REMOVE QUEBRAS DE LINHA PARA NAO PARTIR O PROTOCOLO
        message = message.replace("\r", "").replace("\n", "");

        String comando = message.split(" ", 2)[0];
        // MANTEM COMANDOS DO PROTOCOLO E ADICIONA BARRA EXTRA DE ESCAPE NO RESTO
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
        // SINCRONIZA A ESCRITA NA SOCKET E ENVIA IMEDIATAMENTE COM FLUSH
        synchronized (out) {
            out.write(message + "\n");
            out.flush();
        }
    }


    // Método principal do objecto
    public void run() throws IOException {
        // CONTROLA SE A SAIDA FOI NORMAL COM BYE OU QUEDA INESPERADA DO SERVIDOR
        boolean gotBye = false;
        try {
            String line;
            while ((line = in.readLine()) != null) {

                //formata a mensagem de acordo com o que recebe do servidor
                final String message = formatMessage(line);
                // ATUALIZA A AREA DE CHAT NA THREAD DO SWING PARA EVITAR CONFLITOS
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
            // AVISA O UTILIZADOR SE O SERVIDOR FECHAR A LIGACAO SEM ENVIAR BYE
            if (!gotBye) {
                SwingUtilities.invokeLater(new Runnable() {
                    @Override
                    public void run() {
                        printMessage("Ligação terminada pelo servidor.\n");
                    }
                });
            }
        } catch (IOException ex) {
            // MOSTRA MENSAGEM DE ERRO NA THREAD DO SWING SE A LIGACAO CAIR
            SwingUtilities.invokeLater(new Runnable() {
                @Override
                public void run() {
                    printMessage("Ligação desconectada com o servidor.\n");
                }
            });
        } finally {
            // MARCA COMO FECHADO, BLOQUEIA A CAIXA NA THREAD DO SWING E FECHA A SOCKET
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

    public String formatMessage(String line) {
        // PROTEGE CONTRA LINHAS NULAS PARA EVITAR NULLPOINTEREXCEPTION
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
                // PROTEGE CONTRA MENSAGENS INCOMPLETAS PARA EVITAR ARRAYINDEXOUTOFBOUNDSEXCEPTION
                if (dividida.length < 3) {
                    return line;
                }
                String name = dividida[1];
                String message = dividida[2];
                return name + ": " + message;
            }
            case "NEWNICK": {
                String[] dividida = line.split(" ", 3);
                // PROTEGE CONTRA MENSAGENS INCOMPLETAS PARA EVITAR ARRAYINDEXOUTOFBOUNDSEXCEPTION
                if (dividida.length < 3) {
                    return line;
                }
                String nick = dividida[1];
                String newNick = dividida[2];
                return nick + " mudou de nome para " + newNick;
            }
            case "JOINED": {
                String[] dividida = line.split(" ", 2);
                // PROTEGE CONTRA MENSAGENS INCOMPLETAS PARA EVITAR ARRAYINDEXOUTOFBOUNDSEXCEPTION
                if (dividida.length < 2) {
                    return line;
                }
                String name = dividida[1];
                return name + " entrou.";
            }
            case "LEFT": {
                String[] dividida = line.split(" ", 2);
                // PROTEGE CONTRA MENSAGENS INCOMPLETAS PARA EVITAR ARRAYINDEXOUTOFBOUNDSEXCEPTION
                if (dividida.length < 2) {
                    return line;
                }
                String name = dividida[1];
                return name + " saiu.";
            }
            case "PRIVATE": {
                String[] dividida = line.split(" ", 3);
                // PROTEGE CONTRA MENSAGENS INCOMPLETAS PARA EVITAR ARRAYINDEXOUTOFBOUNDSEXCEPTION
                if (dividida.length < 3) {
                    return line;
                }
                String name = dividida[1];
                String message = dividida[2];
                return "Mensagem privada de " + name + ": " + message;
            }
            default: {
                return line;
            }
        }
    }


    // Instancia o ChatClient e arranca-o invocando o seu método run()
    // * NÃO MODIFICAR *
    public static void main(String[] args) throws IOException {
        ChatClient client = new ChatClient(args[0], Integer.parseInt(args[1]));
        client.run();
    }

}
