import java.io.File;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.Scanner;

public class Main {
    public static void main(String[] args) throws Exception {
        Scanner scanner = new Scanner(System.in);
        String currentDirectory = System.getProperty("user.dir");
        List<Job> jobsList = new ArrayList<>();
        while (true) {
            reapJobs(jobsList);
            System.out.print("$ ");
            if (!scanner.hasNextLine()) {
                break;
            }
            String input = scanner.nextLine().trim();
            System.err.println("DEBUG INPUT: " + input);
            for (int k = 0; k < input.length(); k++) {
                System.err.println("  DEBUG CHAR " + k + ": " + (int)input.charAt(k) + " (" + input.charAt(k) + ")");
            }
            if (input.isEmpty()) {
                continue;
            }

            List<List<Token>> commandsList = parseCommandLine(input);
            for (List<Token> cmd : commandsList) {
                for (Token t : cmd) {
                    System.err.println("DEBUG TOKEN: [" + t.text + "]");
                    for (int j = 0; j < t.text.length(); j++) {
                        System.err.println("  DEBUG TOKEN CHAR " + j + ": " + (int)t.text.charAt(j) + " (" + t.text.charAt(j) + ")");
                    }
                }
            }
            if (commandsList.isEmpty()) {
                continue;
            }

            boolean runInBackground = false;
            List<Token> lastCmdTokens = commandsList.get(commandsList.size() - 1);
            if (!lastCmdTokens.isEmpty()) {
                Token lastToken = lastCmdTokens.get(lastCmdTokens.size() - 1);
                if (!lastToken.isQuoted && lastToken.text.equals("&")) {
                    runInBackground = true;
                    lastCmdTokens.remove(lastCmdTokens.size() - 1);
                    if (lastCmdTokens.isEmpty()) {
                        commandsList.remove(commandsList.size() - 1);
                    }
                }
            }

            if (commandsList.isEmpty()) {
                continue;
            }

            if (commandsList.size() > 1) {
                List<ParsedCommand> commands = new ArrayList<>();
                boolean parseError = false;
                for (List<Token> tokens : commandsList) {
                    ParsedCommand pc = parseCommand(tokens, currentDirectory);
                    if (pc.args.isEmpty()) {
                        parseError = true;
                        break;
                    }
                    commands.add(pc);
                }
                if (parseError || commands.isEmpty()) {
                    continue;
                }

                // Check if there is any builtin in the pipeline
                boolean hasBuiltin = false;
                for (ParsedCommand pc : commands) {
                    if (isBuiltin(pc.args.get(0))) {
                        hasBuiltin = true;
                        break;
                    }
                }

                if (!hasBuiltin) {
                    List<ProcessBuilder> builders = new ArrayList<>();
                    boolean allFound = true;
                    for (int i = 0; i < commands.size(); i++) {
                        ParsedCommand pc = commands.get(i);
                        String cmd = pc.args.get(0);
                        String execPath = getExecutablePath(cmd);
                        if (execPath == null) {
                            Path dp = Paths.get(cmd);
                            if (Files.exists(dp) && Files.isExecutable(dp) && !Files.isDirectory(dp)) {
                                execPath = cmd;
                            }
                        }
                        if (execPath == null) {
                            System.out.println(cmd + ": command not found");
                            allFound = false;
                            break;
                        }
                        List<String> commandArgs = new ArrayList<>();
                        commandArgs.add(execPath);
                        for (int j = 1; j < pc.args.size(); j++) {
                            commandArgs.add(pc.args.get(j));
                        }
                        ProcessBuilder pb = new ProcessBuilder(commandArgs);
                        pb.directory(new File(currentDirectory));
                        
                        if (i == commands.size() - 1) {
                            if (pc.stdoutFile != null) {
                                try {
                                    pb.redirectOutput(pc.appendStdout ? ProcessBuilder.Redirect.appendTo(pc.stdoutFile) : ProcessBuilder.Redirect.to(pc.stdoutFile));
                                } catch (Exception e) {}
                            } else {
                                pb.redirectOutput(ProcessBuilder.Redirect.INHERIT);
                            }
                        } else {
                            pb.redirectOutput(ProcessBuilder.Redirect.PIPE);
                        }
                        
                        if (i == 0) {
                            pb.redirectInput(ProcessBuilder.Redirect.INHERIT);
                        } else {
                            pb.redirectInput(ProcessBuilder.Redirect.PIPE);
                        }
                        
                        if (pc.stderrFile != null) {
                            try {
                                pb.redirectError(pc.appendStderr ? ProcessBuilder.Redirect.appendTo(pc.stderrFile) : ProcessBuilder.Redirect.to(pc.stderrFile));
                            } catch (Exception e) {}
                        } else {
                            pb.redirectError(ProcessBuilder.Redirect.INHERIT);
                        }
                        builders.add(pb);
                    }
                    if (allFound) {
                        try {
                            List<Process> processes = ProcessBuilder.startPipeline(builders);
                            if (runInBackground) {
                                Process lastProcess = processes.get(processes.size() - 1);
                                long pid = lastProcess.pid();
                                int jobId = getNextJobId(jobsList);
                                System.out.println("[" + jobId + "] " + pid);
                                jobsList.add(new Job(jobId, pid, input, "Running", lastProcess));
                            } else {
                                for (Process p : processes) {
                                    p.waitFor();
                                }
                            }
                        } catch (Exception e) {
                            e.printStackTrace();
                        }
                    }
                    continue;
                }

                // If we have builtins, run sequentially with memory buffer passing
                byte[] buffer = new byte[0];
                boolean allValid = true;
                for (int i = 0; i < commands.size(); i++) {
                    ParsedCommand pc = commands.get(i);
                    String cmd = pc.args.get(0);
                    
                    if (isBuiltin(cmd)) {
                        java.io.ByteArrayInputStream bais = new java.io.ByteArrayInputStream(buffer);
                        java.io.ByteArrayOutputStream baos = new java.io.ByteArrayOutputStream();
                        
                        java.io.InputStream oldIn = System.in;
                        PrintStream oldOut = System.out;
                        PrintStream oldErr = System.err;
                        
                        System.setIn(bais);
                        
                        PrintStream redirectOut = null;
                        if (i == commands.size() - 1) {
                            if (pc.stdoutFile != null) {
                                try {
                                    redirectOut = new PrintStream(new java.io.FileOutputStream(pc.stdoutFile, pc.appendStdout));
                                    System.setOut(redirectOut);
                                } catch (Exception e) {}
                            } else {
                                System.setOut(oldOut);
                            }
                        } else {
                            System.setOut(new PrintStream(baos));
                        }
                        
                        PrintStream redirectErr = null;
                        if (pc.stderrFile != null) {
                            try {
                                redirectErr = new PrintStream(new java.io.FileOutputStream(pc.stderrFile, pc.appendStderr));
                                System.setErr(redirectErr);
                            } catch (Exception e) {}
                        }
                        
                        try {
                            executeBuiltin(cmd, pc.args, currentDirectory, jobsList);
                        } finally {
                            System.setIn(oldIn);
                            System.setOut(oldOut);
                            System.setErr(oldErr);
                            if (redirectErr != null) redirectErr.close();
                            if (redirectOut != null) redirectOut.close();
                        }
                        
                        if (i < commands.size() - 1) {
                            buffer = baos.toByteArray();
                        }
                    } else {
                        String execPath = getExecutablePath(cmd);
                        if (execPath == null) {
                            Path dp = Paths.get(cmd);
                            if (Files.exists(dp) && Files.isExecutable(dp) && !Files.isDirectory(dp)) {
                                execPath = cmd;
                            }
                        }
                        if (execPath == null) {
                            System.out.println(cmd + ": command not found");
                            allValid = false;
                            break;
                        }
                        List<String> commandArgs = new ArrayList<>();
                        commandArgs.add(execPath);
                        for (int j = 1; j < pc.args.size(); j++) {
                            commandArgs.add(pc.args.get(j));
                        }
                        
                        try {
                            ProcessBuilder pb = new ProcessBuilder(commandArgs);
                            pb.directory(new File(currentDirectory));
                            pb.redirectInput(ProcessBuilder.Redirect.PIPE);
                            
                            if (i == commands.size() - 1) {
                                if (pc.stdoutFile != null) {
                                    pb.redirectOutput(pc.appendStdout ? ProcessBuilder.Redirect.appendTo(pc.stdoutFile) : ProcessBuilder.Redirect.to(pc.stdoutFile));
                                } else {
                                    pb.redirectOutput(ProcessBuilder.Redirect.INHERIT);
                                }
                            } else {
                                pb.redirectOutput(ProcessBuilder.Redirect.PIPE);
                            }
                            
                            if (pc.stderrFile != null) {
                                pb.redirectError(pc.appendStderr ? ProcessBuilder.Redirect.appendTo(pc.stderrFile) : ProcessBuilder.Redirect.to(pc.stderrFile));
                            } else {
                                pb.redirectError(ProcessBuilder.Redirect.INHERIT);
                            }
                            
                            Process process = pb.start();
                            
                            if (buffer.length > 0) {
                                try (java.io.OutputStream os = process.getOutputStream()) {
                                    os.write(buffer);
                                    os.flush();
                                }
                            } else {
                                process.getOutputStream().close();
                            }
                            
                            if (i < commands.size() - 1) {
                                try (java.io.InputStream is = process.getInputStream()) {
                                    buffer = is.readAllBytes();
                                }
                            }
                            
                            process.waitFor();
                        } catch (Exception e) {
                            e.printStackTrace();
                        }
                    }
                }
                continue;
            }

            ParsedCommand pc = parseCommand(commandsList.get(0), currentDirectory);
            List<String> argsList = pc.args;
            File stdoutFile = pc.stdoutFile;
            boolean appendStdout = pc.appendStdout;
            File stderrFile = pc.stderrFile;
            boolean appendStderr = pc.appendStderr;

            if (argsList.isEmpty()) {
                continue;
            }

            String command = argsList.get(0);

            PrintStream originalOut = System.out;
            PrintStream originalErr = System.err;
            PrintStream redirectOutStream = null;
            PrintStream redirectErrStream = null;

            try {
                if (stdoutFile != null) {
                    if (appendStdout) {
                        redirectOutStream = new PrintStream(new java.io.FileOutputStream(stdoutFile, true));
                    } else {
                        redirectOutStream = new PrintStream(stdoutFile);
                    }
                    System.setOut(redirectOutStream);
                }
                if (stderrFile != null) {
                    if (appendStderr) {
                        redirectErrStream = new PrintStream(new java.io.FileOutputStream(stderrFile, true));
                    } else {
                        redirectErrStream = new PrintStream(stderrFile);
                    }
                    System.setErr(redirectErrStream);
                }

                if (command.equals("exit")) {
                    break;
                } else if (command.equals("echo")) {
                    StringBuilder sb = new StringBuilder();
                    for (int i = 1; i < argsList.size(); i++) {
                        if (i > 1) {
                            sb.append(" ");
                        }
                        sb.append(argsList.get(i));
                    }
                    System.out.println(sb.toString());
                } else if (command.equals("type")) {
                    if (argsList.size() > 1) {
                        String arg = argsList.get(1);
                        if (arg.equals("exit") || arg.equals("echo") || arg.equals("type") || arg.equals("pwd")
                                || arg.equals("cd") || arg.equals("jobs")) {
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
                    String targetDir = argsList.size() > 1 ? argsList.get(1) : "~";
                    Path path;
                    if (targetDir.startsWith("/")) {
                        path = Paths.get(targetDir);
                    } else if (targetDir.startsWith("~")) {
                        String home = System.getenv("HOME");
                        if (home == null) {
                            home = System.getProperty("user.home");
                        }
                        String sub = targetDir.substring(1);
                        if (sub.startsWith("/") || sub.startsWith("\\")) {
                            sub = sub.substring(1);
                        }
                        path = Paths.get(home, sub);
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
                } else if (command.equals("jobs")) {
                    List<Job> finishedJobs = new ArrayList<>();
                    for (int i = 0; i < jobsList.size(); i++) {
                        Job job = jobsList.get(i);
                        boolean isAlive = job.process.isAlive();
                        String status = isAlive ? "Running" : "Done";
                        String statusPadded = String.format("%-24s", status);
                        String marker = " ";
                        if (i == jobsList.size() - 1) {
                            marker = "+";
                        } else if (i == jobsList.size() - 2) {
                            marker = "-";
                        }

                        String cmdStr = job.commandString;
                        if (!isAlive && cmdStr.endsWith("&")) {
                            cmdStr = cmdStr.substring(0, cmdStr.length() - 1).trim();
                        }

                        System.out.println("[" + job.jobId + "]" + marker + "  " + statusPadded + cmdStr);

                        if (!isAlive) {
                            finishedJobs.add(job);
                        }
                    }
                    jobsList.removeAll(finishedJobs);
                } else {
                    String execPath = getExecutablePath(command);
                    if (execPath == null) {
                        Path directPath = Paths.get(command);
                        if (Files.exists(directPath) && Files.isExecutable(directPath)
                                && !Files.isDirectory(directPath)) {
                            execPath = command;
                        }
                    }

                    if (execPath != null) {
                        List<String> commandArgs = new ArrayList<>();
                        commandArgs.add(command);
                        for (int i = 1; i < argsList.size(); i++) {
                            commandArgs.add(argsList.get(i));
                        }
                        try {
                            ProcessBuilder pb = new ProcessBuilder(commandArgs);
                            pb.directory(new File(currentDirectory));

                            if (stdoutFile != null) {
                                if (appendStdout) {
                                    pb.redirectOutput(ProcessBuilder.Redirect.appendTo(stdoutFile));
                                } else {
                                    pb.redirectOutput(ProcessBuilder.Redirect.to(stdoutFile));
                                }
                            } else {
                                pb.redirectOutput(ProcessBuilder.Redirect.INHERIT);
                            }

                            if (stderrFile != null) {
                                if (appendStderr) {
                                    pb.redirectError(ProcessBuilder.Redirect.appendTo(stderrFile));
                                } else {
                                    pb.redirectError(ProcessBuilder.Redirect.to(stderrFile));
                                }
                            } else {
                                pb.redirectError(ProcessBuilder.Redirect.INHERIT);
                            }

                            pb.redirectInput(ProcessBuilder.Redirect.INHERIT);

                            Process process = pb.start();
                            if (runInBackground) {
                                long pid = process.pid();
                                int jobId = getNextJobId(jobsList);
                                originalOut.println("[" + jobId + "] " + pid);
                                jobsList.add(new Job(jobId, pid, input, "Running", process));
                            } else {
                                process.waitFor();
                            }
                        } catch (Exception e) {
                            e.printStackTrace();
                        }
                    } else {
                        System.out.println(command + ": command not found");
                    }
                }
            } catch (Exception e) {
                e.printStackTrace();
            } finally {
                if (redirectOutStream != null) {
                    redirectOutStream.close();
                }
                if (redirectErrStream != null) {
                    redirectErrStream.close();
                }
                System.setOut(originalOut);
                System.setErr(originalErr);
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

    private static void reapJobs(List<Job> jobsList) {
        if (!jobsList.isEmpty()) {
            try {
                Thread.sleep(100);
            } catch (InterruptedException e) {
            }
        }
        List<Job> finishedJobs = new ArrayList<>();
        for (int i = 0; i < jobsList.size(); i++) {
            Job job = jobsList.get(i);
            boolean isAlive = job.process.isAlive();
            if (!isAlive) {
                String status = "Done";
                String statusPadded = String.format("%-24s", status);
                String marker = " ";
                if (i == jobsList.size() - 1) {
                    marker = "+";
                } else if (i == jobsList.size() - 2) {
                    marker = "-";
                }

                String cmdStr = job.commandString;
                if (cmdStr.endsWith("&")) {
                    cmdStr = cmdStr.substring(0, cmdStr.length() - 1).trim();
                }

                System.out.println("[" + job.jobId + "]" + marker + "  " + statusPadded + cmdStr);
                finishedJobs.add(job);
            }
        }
        jobsList.removeAll(finishedJobs);
    }

    private static int getNextJobId(List<Job> jobsList) {
        if (jobsList.isEmpty()) {
            return 1;
        }
        int max = 0;
        for (Job job : jobsList) {
            if (job.jobId > max) {
                max = job.jobId;
            }
        }
        return max + 1;
    }

    static class Job {
        int jobId;
        long pid;
        String commandString;
        String status;
        Process process;

        Job(int jobId, long pid, String commandString, String status, Process process) {
            this.jobId = jobId;
            this.pid = pid;
            this.commandString = commandString;
            this.status = status;
            this.process = process;
        }
    }

    static class ParsedCommand {
        List<String> args;
        File stdoutFile;
        boolean appendStdout;
        File stderrFile;
        boolean appendStderr;
    }

    static class Token {
        String text;
        boolean isQuoted;

        Token(String text, boolean isQuoted) {
            this.text = text;
            this.isQuoted = isQuoted;
        }

        @Override
        public String toString() {
            return text;
        }
    }

    private static List<List<Token>> parseCommandLine(String input) {
        List<List<Token>> commandsList = new ArrayList<>();
        List<Token> currentCommand = new ArrayList<>();
        StringBuilder currentTokenText = new StringBuilder();
        boolean inSingleQuotes = false;
        boolean inDoubleQuotes = false;
        boolean argStarted = false;
        boolean currentTokenQuoted = false;

        for (int i = 0; i < input.length(); i++) {
            char c = input.charAt(i);

            if (inSingleQuotes) {
                if (c == '\'') {
                    inSingleQuotes = false;
                    argStarted = true;
                    currentTokenQuoted = true;
                } else {
                    currentTokenText.append(c);
                    argStarted = true;
                    currentTokenQuoted = true;
                }
            } else if (inDoubleQuotes) {
                if (c == '"') {
                    inDoubleQuotes = false;
                    argStarted = true;
                    currentTokenQuoted = true;
                } else if (c == '\\' && i + 1 < input.length()) {
                    char next = input.charAt(i + 1);
                    if (next == '"' || next == '\\' || next == '$' || next == '\n') {
                        currentTokenText.append(next);
                        i++;
                    } else {
                        currentTokenText.append(c);
                    }
                    argStarted = true;
                    currentTokenQuoted = true;
                } else {
                    currentTokenText.append(c);
                    argStarted = true;
                    currentTokenQuoted = true;
                }
            } else {
                if (c == '\'') {
                    inSingleQuotes = true;
                    argStarted = true;
                    currentTokenQuoted = true;
                } else if (c == '"') {
                    inDoubleQuotes = true;
                    argStarted = true;
                    currentTokenQuoted = true;
                } else if (c == '\\' && i + 1 < input.length()) {
                    currentTokenText.append(input.charAt(i + 1));
                    i++;
                    argStarted = true;
                } else if (c == ' ' || c == '\t') {
                    if (argStarted) {
                        currentCommand.add(new Token(currentTokenText.toString(), currentTokenQuoted));
                        currentTokenText.setLength(0);
                        argStarted = false;
                        currentTokenQuoted = false;
                    }
                } else if (c == '|') {
                    if (argStarted) {
                        currentCommand.add(new Token(currentTokenText.toString(), currentTokenQuoted));
                        currentTokenText.setLength(0);
                        argStarted = false;
                        currentTokenQuoted = false;
                    }
                    if (!currentCommand.isEmpty()) {
                        commandsList.add(currentCommand);
                        currentCommand = new ArrayList<>();
                    }
                } else {
                    currentTokenText.append(c);
                    argStarted = true;
                }
            }
        }

        if (argStarted) {
            currentCommand.add(new Token(currentTokenText.toString(), currentTokenQuoted));
        }
        if (!currentCommand.isEmpty()) {
            commandsList.add(currentCommand);
        }

        return commandsList;
    }

    private static ParsedCommand parseCommand(List<Token> tokens, String currentDirectory) {
        List<String> argsList = new ArrayList<>();
        File stdoutFile = null;
        boolean appendStdout = false;
        File stderrFile = null;
        boolean appendStderr = false;

        for (int i = 0; i < tokens.size(); i++) {
            Token token = tokens.get(i);
            String arg = token.text;
            if (!token.isQuoted && (arg.equals(">") || arg.equals("1>"))) {
                if (i + 1 < tokens.size()) {
                    String filename = tokens.get(i + 1).text;
                    Path p = Paths.get(filename);
                    if (!p.isAbsolute()) {
                        p = Paths.get(currentDirectory, filename);
                    }
                    stdoutFile = p.toFile();
                    appendStdout = false;
                    i++;
                }
            } else if (!token.isQuoted && (arg.equals(">>") || arg.equals("1>>"))) {
                if (i + 1 < tokens.size()) {
                    String filename = tokens.get(i + 1).text;
                    Path p = Paths.get(filename);
                    if (!p.isAbsolute()) {
                        p = Paths.get(currentDirectory, filename);
                    }
                    stdoutFile = p.toFile();
                    appendStdout = true;
                    i++;
                }
            } else if (!token.isQuoted && arg.equals("2>")) {
                if (i + 1 < tokens.size()) {
                    String filename = tokens.get(i + 1).text;
                    Path p = Paths.get(filename);
                    if (!p.isAbsolute()) {
                        p = Paths.get(currentDirectory, filename);
                    }
                    stderrFile = p.toFile();
                    appendStderr = false;
                    i++;
                }
            } else if (!token.isQuoted && arg.equals("2>>")) {
                if (i + 1 < tokens.size()) {
                    String filename = tokens.get(i + 1).text;
                    Path p = Paths.get(filename);
                    if (!p.isAbsolute()) {
                        p = Paths.get(currentDirectory, filename);
                    }
                    stderrFile = p.toFile();
                    appendStderr = true;
                    i++;
                }
            } else {
                argsList.add(arg);
            }
        }
        ParsedCommand pc = new ParsedCommand();
        pc.args = argsList;
        pc.stdoutFile = stdoutFile;
        pc.appendStdout = appendStdout;
        pc.stderrFile = stderrFile;
        pc.appendStderr = appendStderr;
        return pc;
    }



    private static boolean isBuiltin(String command) {
        return command.equals("exit") || command.equals("echo") || command.equals("type")
                || command.equals("pwd") || command.equals("cd") || command.equals("jobs");
    }

    private static void executeBuiltin(
        String command,
        List<String> argsList,
        String currentDirectory,
        List<Job> jobsList
    ) {
        if (command.equals("echo")) {
            StringBuilder sb = new StringBuilder();
            for (int i = 1; i < argsList.size(); i++) {
                if (i > 1) {
                    sb.append(" ");
                }
                sb.append(argsList.get(i));
            }
            System.out.println(sb.toString());
        } else if (command.equals("type")) {
            if (argsList.size() > 1) {
                String arg = argsList.get(1);
                if (isBuiltin(arg)) {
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
        } else if (command.equals("jobs")) {
            List<Job> finishedJobs = new ArrayList<>();
            for (int i = 0; i < jobsList.size(); i++) {
                Job job = jobsList.get(i);
                boolean isAlive = job.process.isAlive();
                String status = isAlive ? "Running" : "Done";
                String statusPadded = String.format("%-24s", status);
                String marker = " ";
                if (i == jobsList.size() - 1) {
                    marker = "+";
                } else if (i == jobsList.size() - 2) {
                    marker = "-";
                }

                String cmdStr = job.commandString;
                if (!isAlive && cmdStr.endsWith("&")) {
                    cmdStr = cmdStr.substring(0, cmdStr.length() - 1).trim();
                }

                System.out.println("[" + job.jobId + "]" + marker + "  " + statusPadded + cmdStr);

                if (!isAlive) {
                    finishedJobs.add(job);
                }
            }
            jobsList.removeAll(finishedJobs);
        } else if (command.equals("cd")) {
            String targetDir = argsList.size() > 1 ? argsList.get(1) : "~";
            Path path;
            if (targetDir.startsWith("/")) {
                path = Paths.get(targetDir);
            } else if (targetDir.startsWith("~")) {
                String home = System.getenv("HOME");
                if (home == null) {
                    home = System.getProperty("user.home");
                }
                String sub = targetDir.substring(1);
                if (sub.startsWith("/") || sub.startsWith("\\")) {
                    sub = sub.substring(1);
                }
                path = Paths.get(home, sub);
            } else {
                path = Paths.get(currentDirectory, targetDir);
            }
            path = path.normalize();
            File dir = path.toFile();
            if (!(dir.exists() && dir.isDirectory())) {
                System.out.println("cd: " + targetDir + ": No such file or directory");
            }
        }
    }
}
