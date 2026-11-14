package sosimulator.fs;

import java.util.Map;
import java.util.TreeMap;

public class DirectoryNode extends FsNode{
    private final Map<String, FsNode> children = new TreeMap<>();

    public DirectoryNode(String name) { super(name); }

    public Map<String, FsNode> getChildren() { return children; }
    public FsNode get(String n) { return children.get(n); }

    public void add(FsNode node) {
        children.put(node.getName(), node);
        node.setParent(this);
    }

    public void remove(String n) {
        FsNode node = children.remove(n);
        if (node != null) node.setParent(null);
    }
}
