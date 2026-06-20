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
            String input = scanner.nextLine();
            if (input.equals("exit 0")) {
                break;
            }
            System.out.println(input + ": command not found");
        }
    }
}

