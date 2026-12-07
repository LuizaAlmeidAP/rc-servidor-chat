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


    // Método a usar para acrescentar uma string à caixa de texto
    // * NÃO MODIFICAR *
    public void printMessage(final String message) {
        chatArea.append(message);
    }

    //Criei pq estava ocupando muito espaço no construtor, espero que não seja um problema
    // Nada foi mudado
    public void graficalInterface(){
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

    }


    // Construtor
    public ChatClient(String server, int port) throws IOException {

        // Inicialização da interface gráfica --- * NÃO MODIFICAR *
            graficalInterface();
        // --- Fim da inicialização da interface gráfica

        // Se for necessário adicionar código de inicialização ao
        // construtor, deve ser colocado aqui
        socket = new Socket(server, port);
        in = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
        out = new BufferedWriter(new OutputStreamWriter(socket.getOutputStream(), StandardCharsets.UTF_8));

    }


    // Método invocado sempre que o utilizador insere uma mensagem
    // na caixa de entrada
    public void newMessage(String message) throws IOException {
        // PREENCHER AQUI com código que envia a mensagem ao servidor
        String comando = message.split(" ", 2)[0];
        //Se for um comando pro servidor deixa como esta
        switch (comando) {
            case "/priv":
            case "/nick":
            case "/join":
            case "/leave":
            case "/bye":
            {
                break;
            }
            default:{
                //se começarem por um ou mais caracteres ‘/’ é necessário fazer o seu escape, incluindo um carácter ‘/’ adicional
                if(comando.startsWith("/")) {
                    message = "/" + message;
                }
                break;
            }
        }
        out.write(message + "\n");
        out.flush();


    }


    // Método principal do objecto
    public void run() throws IOException {
        // PREENCHER AQUI
        try {
            String line;
            while ((line = in.readLine()) != null) {

                //formata a mensagem de acordo com o que recebe do servidor
                String message = formatMessage(line);
                printMessage(message + "\n");
                //Ligação terminada
                if(line.equals("BYE")){
                    break;
                }

            }
        } catch (IOException ex) {
            printMessage("Ligação desconectada com o servidor.\n");

        }
        finally {
            chatBox.setEditable(false);
            if (socket != null && !socket.isClosed()) {
                socket.close();
            }
        }
    }

    public String formatMessage(String line) {
        String comandoServidor = line.split(" ", 2)[0];
        switch (comandoServidor){
            case "OK": {
                return  "OK";

        }
            case "ERROR": {
                return  "ERROR";
            }
            case "BYE": {
                return  "BYE";
            }
            case "MESSAGE":{
                String [] dividida  =  line.split(" ", 3);
                String name = dividida[1];
                String message = dividida[2];
                return name + ": " + message;
            }
            case "NEWNICK":{
                String [] dividida =  line.split(" ", 3);
                String nick = dividida[1];
                String newNick = dividida[2];
                return nick + " mudou de nome para " + newNick;
            }
            case "JOINED":{
                String [] dividida =  line.split(" ", 2);
                String name = dividida[1];
                return name + " entrou.";
            }
            case "LEFT":{
                String [] dividida =  line.split(" ", 2);
                String name = dividida[1];
                return name + " saiu.";
            }
            case "PRIVATE":{
                String [] dividida =  line.split(" ", 3);
                String name = dividida[1];
                String message = dividida[2];
                return "Mensagem privada de " + name + ": " + message;


            }
            default:{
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