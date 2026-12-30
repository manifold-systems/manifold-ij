package ext.highlight;

// This should NOT produce an error because the record component 'foo' satisfies the interface property
public record TestRecord(String foo) implements MyInterface
{
}