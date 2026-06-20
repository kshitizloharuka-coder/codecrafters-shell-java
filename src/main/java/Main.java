import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Scanner;

public class Main {
    public static void main(String[] args) throws Exception {
        // Uncomment the code below to pass the first stage
        Scanner scanner = new Scanner(System.in);
        while (true) {
            System.out.print("$ ");
            if (!scanner.hasNextLine()) {
                break;
            }
            String input = scanner.nextLine().trim();
            if (input.isEmpty()) {
                continue;
            }
            String[] parts = input.split("\\s+");
            String command = parts[0];
            if (command.equals("exit")) {
                break;
            } else if (input.startsWith("echo ")) {
                System.out.println(input.substring(5));
            } else if (input.equals("echo")) {
                System.out.println();
            } else if (command.equals("type")) {
                if (parts.length > 1) {
                    String arg = parts[1];
                    if (arg.equals("exit") || arg.equals("echo") || arg.equals("type")) {
                        System.out.println(arg + " is a shell builtin");
                    } else {
                        String execPath = getExecutablePath(arg);
                        if (execPath != null) {
                            System.out.println(arg + " is " + execPath);
                        } else {
                            System.out.println(arg + ": not found");
                        }
                    }
                }
            } else {
                System.out.println(input + ": command not found");
            }
        }
    }

    private static String getExecutablePath(String command) {
        String pathEnv = System.getenv("PATH");
        if (pathEnv == null) {
            return null;
        }
        String[] dirs = pathEnv.split(File.pathSeparator);
        for (String dir : dirs) {
            Path path = Paths.get(dir, command);
            if (Files.exists(path) && Files.isExecutable(path) && !Files.isDirectory(path)) {
                return path.toString();
            }
        }
        return null;
    }
}
