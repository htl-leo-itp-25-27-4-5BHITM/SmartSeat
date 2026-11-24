package at.htl.smartseat.simulator;

import java.io.PrintWriter;
import java.util.Locale;

public final class TerminalCommandProcessor {
    public record Result(boolean accepted, boolean quit) {}

    private final SimulatorController controller;
    private final PrintWriter output;

    public TerminalCommandProcessor(SimulatorController controller, PrintWriter output) {
        this.controller = controller;
        this.output = output;
    }

    public Result execute(String input) {
        String command = input == null ? "" : input.trim().toLowerCase(Locale.ROOT).replaceAll("\\s+", " ");
        switch (command) {
            case "motion on" -> controller.motion(true);
            case "motion off" -> controller.motion(false);
            case "disconnect" -> controller.disconnect();
            case "reconnect" -> controller.reconnect();
            case "status" -> output.println(controller.status().render());
            case "quit" -> { return new Result(true, true); }
            case "help" -> output.println(usage());
            default -> {
                output.println("Unknown command. " + usage());
                output.flush();
                return new Result(false, false);
            }
        }
        output.flush();
        return new Result(true, false);
    }

    public static String usage() {
        return "Commands: motion on | motion off | disconnect | reconnect | status | quit | help";
    }
}
