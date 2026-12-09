package academy.dealradar;

import academy.dealradar.cli.DealRadarCommand;
import picocli.CommandLine;

/** Точка входа в Deal Radar. */
public final class Main {

    private Main() {}

    public static void main(String[] args) {
        var effectiveArgs = args.length == 0 ? new String[] {"--help"} : args;
        var exitCode = new CommandLine(new DealRadarCommand()).execute(effectiveArgs);
        System.exit(exitCode);
    }
}
