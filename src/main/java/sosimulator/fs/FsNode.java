package sosimulator.fs;

public class FsNode {
    protected String name;
    protected DirectoryNode parent;
    protected int metaBlock = -1;

    protected FsNode(String name) { this.name = name; }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public DirectoryNode getParent() {
        return parent;
    }

    public void setParent(DirectoryNode parent) {
        this.parent = parent;
    }

    public int getMetaBlock() { return metaBlock; }

    public void setMetaBlock(int b) { this.metaBlock = b; }

    public String getPath() {
        if (parent == null) return "/";
        String p = parent.getPath();
        return (p.equals("/") ? "" : p) + "/" + name;
    }
}
