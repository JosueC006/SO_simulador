package sosimulator.fs;

public class FsNode {
    protected String name;
    protected DirectoryNode parent;
    protected int metaBlock = -1;
    protected String owner = "root";
    protected String group = "admin";
    protected int mode = 0644;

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

    public String getOwner() { return owner; }

    public void setOwner(String owner) { this.owner = owner; }

    public String getGroup() { return group; }

    public void setGroup(String group) { this.group = group; }

    public int getMode() { return mode; }

    public void setMode(int mode) { this.mode = mode; }

    public String getPath() {
        if (parent == null) return "/";
        String p = parent.getPath();
        return (p.equals("/") ? "" : p) + "/" + name;
    }
}
