package aptiv.multidisplay;
public class MultiDisplayPropertyValue {
    private final int propId;
    private final Object value;
    public MultiDisplayPropertyValue(int propId, Object value) { this.propId = propId; this.value = value; }
    public int getPropertyId() { return propId; }
    public Object getValue() { return value; }
}
