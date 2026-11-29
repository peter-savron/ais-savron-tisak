package si.fri.ais.common.api.cli;

import jakarta.enterprise.context.ApplicationScoped;

import java.io.PrintWriter;
import java.util.List;

@ApplicationScoped
public class CliListPrinter {
    public void printList(PrintWriter out, List<String> entries, int offset) {
        String indent = " ".repeat(offset);
        entries.forEach(entry -> out.println(indent + entry));
        out.flush();
    }
}
