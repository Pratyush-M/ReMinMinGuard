
package tw.fatminmin.xposed.minminguard.next.blocker;

import java.util.Arrays;
import java.util.Collection;

public final class UrlPatternMatcher
{
    private final int[] failure;
    private final boolean[] output;

    private final int[] offsets;
    private final char[] edgeChars;
    private final int[] edgeTargets;

    public UrlPatternMatcher(Collection<String> patterns)
    {
        int capacity = 1024;
        int nodeCount = 1;

        // Temporary trie representation.
        int[] firstChild = new int[capacity];
        int[] nextSibling = new int[capacity];
        char[] incomingChar = new char[capacity];
        boolean[] terminal = new boolean[capacity];

        Arrays.fill(firstChild, -1);

        // Build the trie from the supplied patterns.
        for (String pattern : patterns)
        {
            if (pattern == null || pattern.length() == 0)
                continue;

            int current = 0;

            for (int i = 0; i < pattern.length(); i++)
            {
                char ch = pattern.charAt(i);
                int child = -1;

                for (int candidate = firstChild[current];
                     candidate != -1;
                     candidate = nextSibling[candidate])
                {
                    if (incomingChar[candidate] == ch)
                    {
                        child = candidate;
                        break;
                    }
                }

                if (child == -1)
                {
                    if (nodeCount == capacity)
                    {
                        int oldCapacity = capacity;
                        capacity *= 2;

                        firstChild = Arrays.copyOf(firstChild, capacity);
                        nextSibling = Arrays.copyOf(nextSibling, capacity);
                        incomingChar = Arrays.copyOf(incomingChar, capacity);
                        terminal = Arrays.copyOf(terminal, capacity);

                        Arrays.fill(firstChild, oldCapacity, capacity, -1);
                    }

                    child = nodeCount++;
                    incomingChar[child] = ch;

                    nextSibling[child] = firstChild[current];
                    firstChild[current] = child;
                }

                current = child;
            }

            terminal[current] = true;
        }

        // Convert linked trie edges into compact, sorted arrays.
        offsets = new int[nodeCount + 1];

        int edgeCount = 0;

        for (int parent = 0; parent < nodeCount; parent++)
        {
            offsets[parent] = edgeCount;

            for (int child = firstChild[parent];
                 child != -1;
                 child = nextSibling[child])
            {
                edgeCount++;
            }
        }

        offsets[nodeCount] = edgeCount;

        edgeChars = new char[edgeCount];
        edgeTargets = new int[edgeCount];

        for (int parent = 0; parent < nodeCount; parent++)
        {
            int position = offsets[parent];

            for (int child = firstChild[parent];
                 child != -1;
                 child = nextSibling[child])
            {
                edgeChars[position] = incomingChar[child];
                edgeTargets[position] = child;
                position++;
            }

            // Sort each node's transitions by character.
            int start = offsets[parent];
            int end = offsets[parent + 1];

            for (int i = start + 1; i < end; i++)
            {
                char keyChar = edgeChars[i];
                int keyTarget = edgeTargets[i];
                int j = i - 1;

                while (j >= start && edgeChars[j] > keyChar)
                {
                    edgeChars[j + 1] = edgeChars[j];
                    edgeTargets[j + 1] = edgeTargets[j];
                    j--;
                }

                edgeChars[j + 1] = keyChar;
                edgeTargets[j + 1] = keyTarget;
            }
        }

        // Build failure links using breadth-first traversal.
        failure = new int[nodeCount];
        output = terminal.clone();

        int[] queue = new int[nodeCount];
        int head = 0;
        int tail = 0;

        // Root's immediate children have failure link zero.
        for (int i = offsets[0]; i < offsets[1]; i++)
        {
            queue[tail++] = edgeTargets[i];
        }

        while (head < tail)
        {
            int state = queue[head++];

            for (int i = offsets[state]; i < offsets[state + 1]; i++)
            {
                char ch = edgeChars[i];
                int child = edgeTargets[i];

                int fallback = failure[state];
                int target = findChild(fallback, ch);

                while (target == -1 && fallback != 0)
                {
                    fallback = failure[fallback];
                    target = findChild(fallback, ch);
                }

                failure[child] = target == -1 ? 0 : target;

                // Inherit matches from the failure state.
                if (output[failure[child]])
                {
                    output[child] = true;
                }

                queue[tail++] = child;
            }
        }
    }

    private int findChild(int state, char ch)
    {
        int low = offsets[state];
        int high = offsets[state + 1] - 1;

        while (low <= high)
        {
            int mid = (low + high) >>> 1;
            char value = edgeChars[mid];

            if (value == ch)
                return edgeTargets[mid];

            if (value < ch)
                low = mid + 1;
            else
                high = mid - 1;
        }

        return -1;
    }

    public boolean containsAny(String text)
    {
        if (text == null || text.length() == 0)
            return false;

        int state = 0;

        for (int i = 0; i < text.length(); i++)
        {
            char ch = text.charAt(i);
            int next = findChild(state, ch);

            while (next == -1 && state != 0)
            {
                state = failure[state];
                next = findChild(state, ch);
            }

            if (next != -1)
                state = next;

            if (output[state])
                return true;
        }

        return false;
    }
}
