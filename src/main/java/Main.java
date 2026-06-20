import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.Scanner;

public class Main {
    public static void main(String[] args) throws Exception {
        // Uncomment the code below to pass the first stage
        Scanner scanner = new Scanner(System.in);
        String currentDirectory = System.getProperty("user.dir");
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
                    if (arg.equals("exit") || arg.equals("echo") || arg.equals("type") || arg.equals("pwd") || arg.equals("cd")) {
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
            } else if (command.equals("pwd")) {
                System.out.println(currentDirectory);
            } else if (command.equals("cd")) {
                String targetDir = parts.length > 1 ? parts[1] : "~";
                Path path;
                if (targetDir.startsWith("/")) {
                    path = Paths.get(targetDir);
                } else if (targetDir.startsWith("~")) {
                    String home = System.getenv("HOME");
                    if (home == null) {
                        home = System.getProperty("user.home");
                    }
                    path = Paths.get(home, targetDir.substring(1));
                } else {
                    path = Paths.get(currentDirectory, targetDir);
                }
                path = path.normalize();
                File dir = path.toFile();
                if (dir.exists() && dir.isDirectory()) {
                    currentDirectory = path.toAbsolutePath().toString();
                } else {
                    System.out.println("cd: " + targetDir + ": No such file or directory");
                }
            } else {
                String execPath = getExecutablePath(command);
                if (execPath == null) {
                    Path directPath = Paths.get(command);
                    if (Files.exists(directPath) && Files.isExecutable(directPath) && !Files.isDirectory(directPath)) {
                        execPath = command;
                    }
                }

                if (execPath != null) {
                    List<String> commandArgs = new ArrayList<>();
                    commandArgs.add(command);
                    for (int i = 1; i < parts.length; i++) {
                        commandArgs.add(parts[i]);
                    }
                    try {
                        ProcessBuilder pb = new ProcessBuilder(commandArgs);
                        pb.directory(new File(currentDirectory));
                        pb.inheritIO();
                        Process process = pb.start();
                        process.waitFor();
                    } catch (Exception e) {
                        e.printStackTrace();
                    }
                } else {
                    System.out.println(command + ": command not found");
                }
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
