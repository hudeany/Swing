package de.soderer.swing;

import java.awt.datatransfer.Clipboard;
import java.awt.datatransfer.DataFlavor;
import java.awt.datatransfer.Transferable;
import java.awt.event.InputEvent;
import java.io.File;
import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import javax.swing.Icon;
import javax.swing.JComponent;
import javax.swing.TransferHandler;
import javax.swing.UIManager;
import javax.swing.text.JTextComponent;

/**
 * Allows dropping a file or directory (e.g. from the file manager) onto a path field, which then gets the
 * absolute path of the dropped item. Text drag and drop, copy, cut and paste keep working via the field's
 * original transfer handler.
 *
 * <p>
 * Supports the java file list flavor (Windows, macOS and most Linux desktops) and the
 * {@code text/uri-list} flavor, which some Linux/X11 file managers deliver instead.
 * Files copied in the file manager and pasted into the field are handled the same way.
 * </p>
 *
 * <pre>
 * FileDropSupport.install(pathField);
 * FileDropSupport.install(importFileField, FileDropSupport.Accept.FILES, file -&gt; detectDataType(file));
 * </pre>
 */
public class FileDropSupport {
	/**
	 * Kinds of dropped items a field accepts.
	 */
	public enum Accept {
		/** Only regular files, dropped directories are ignored */
		FILES,

		/** Only directories, dropped regular files are ignored */
		DIRECTORIES,

		/** Files and directories */
		FILES_AND_DIRECTORIES;

		/**
		 * Checks whether a dropped item is accepted.
		 *
		 * @param file dropped item
		 * @return true if the item is accepted
		 */
		public boolean accepts(final File file) {
			switch (this) {
				case FILES:
					return !file.isDirectory();
				case DIRECTORIES:
					return file.isDirectory();
				case FILES_AND_DIRECTORIES:
				default:
					return true;
			}
		}
	}

	/** Flavor used by some Linux/X11 file managers for dragged files instead of the java file list flavor */
	public static final DataFlavor URI_LIST_FLAVOR = createUriListFlavor();

	private FileDropSupport() {
		// Utility class
	}

	/**
	 * Enables dropping files and directories onto the field.
	 *
	 * @param field path field
	 */
	public static void install(final JTextComponent field) {
		install(field, Accept.FILES_AND_DIRECTORIES, null);
	}

	/**
	 * Enables dropping files and/or directories onto the field.
	 *
	 * @param field  path field
	 * @param accept kinds of dropped items the field accepts
	 */
	public static void install(final JTextComponent field, final Accept accept) {
		install(field, accept, null);
	}

	/**
	 * Enables dropping files and/or directories onto the field. On a drop, the field gets the absolute path of the first
	 * accepted item, then the callback is called. The callback can be used for checks which are otherwise triggered by
	 * key listeners (which a drop does not trigger) or e.g. to detect a data type from the file extension.
	 * Drops are rejected while the field is disabled or not editable.
	 *
	 * @param field    path field
	 * @param accept   kinds of dropped items the field accepts, null for files and directories
	 * @param onDrop   called with the dropped item after the field text was set, may be null
	 */
	public static void install(final JTextComponent field, final Accept accept, final Consumer<File> onDrop) {
		if (field == null) {
			throw new IllegalArgumentException("Field must not be null");
		}
		final TransferHandler originalHandler = field.getTransferHandler();
		if (originalHandler instanceof FileDropTransferHandler) {
			// Already installed: replace the settings, but keep the original handler of the field
			field.setTransferHandler(new FileDropTransferHandler(field, ((FileDropTransferHandler) originalHandler).originalHandler, accept == null ? Accept.FILES_AND_DIRECTORIES : accept, onDrop));
		} else {
			field.setTransferHandler(new FileDropTransferHandler(field, originalHandler, accept == null ? Accept.FILES_AND_DIRECTORIES : accept, onDrop));
		}
	}

	/**
	 * Checks whether a transfer contains dropped files (java file list or uri list).
	 *
	 * @param support transfer support
	 * @return true if the transfer contains files
	 */
	public static boolean isFileTransfer(final TransferHandler.TransferSupport support) {
		return support.isDataFlavorSupported(DataFlavor.javaFileListFlavor)
				|| (URI_LIST_FLAVOR != null && support.isDataFlavorSupported(URI_LIST_FLAVOR));
	}

	/**
	 * Reads the dropped files of a transfer. Entries of an uri list which are no file uris are skipped.
	 *
	 * @param transferable transferred data
	 * @return the dropped files, empty if none could be read
	 */
	public static List<File> getFiles(final Transferable transferable) {
		final List<File> files = new ArrayList<>();
		try {
			if (transferable.isDataFlavorSupported(DataFlavor.javaFileListFlavor)) {
				for (final Object item : (List<?>) transferable.getTransferData(DataFlavor.javaFileListFlavor)) {
					if (item instanceof final File file) {
						files.add(file);
					}
				}
			} else if (URI_LIST_FLAVOR != null && transferable.isDataFlavorSupported(URI_LIST_FLAVOR)) {
				files.addAll(parseUriList((String) transferable.getTransferData(URI_LIST_FLAVOR)));
			}
		} catch (@SuppressWarnings("unused") final Exception e) {
			// Unsupported or unreadable drop data
		}
		return files;
	}

	/**
	 * Parses a {@code text/uri-list} (RFC 2483): one uri per line, lines starting with '#' are comments.
	 *
	 * @param uriList uri list
	 * @return the contained files, uris which are no file uris are skipped
	 */
	static List<File> parseUriList(final String uriList) {
		final List<File> files = new ArrayList<>();
		if (uriList != null) {
			for (final String line : uriList.split("\r?\n")) {
				final String trimmedLine = line.trim();
				if (!trimmedLine.isEmpty() && !trimmedLine.startsWith("#")) {
					try {
						files.add(new File(new URI(trimmedLine)));
					} catch (@SuppressWarnings("unused") final Exception e) {
						// Not a file uri
					}
				}
			}
		}
		return files;
	}

	private static DataFlavor createUriListFlavor() {
		try {
			return new DataFlavor("text/uri-list;class=java.lang.String");
		} catch (@SuppressWarnings("unused") final ClassNotFoundException e) {
			return null;
		}
	}

	/**
	 * Transfer handler accepting dropped files, other transfers are delegated to the original handler of the field.
	 */
	private static final class FileDropTransferHandler extends TransferHandler {
		private static final long serialVersionUID = 6015287335402867133L;

		private final JTextComponent field;
		private final TransferHandler originalHandler;
		private final Accept accept;
		private final transient Consumer<File> onDrop;

		private FileDropTransferHandler(final JTextComponent field, final TransferHandler originalHandler, final Accept accept, final Consumer<File> onDrop) {
			this.field = field;
			this.originalHandler = originalHandler;
			this.accept = accept;
			this.onDrop = onDrop;
		}

		@Override
		public boolean canImport(final TransferSupport support) {
			if (isFileTransfer(support)) {
				if (!field.isEnabled() || !field.isEditable()) {
					return false;
				}
				// Files must not be moved away by the file manager
				if (support.isDrop() && (support.getSourceDropActions() & COPY) == COPY) {
					support.setDropAction(COPY);
				}
				return true;
			} else {
				return originalHandler != null && originalHandler.canImport(support);
			}
		}

		@Override
		public boolean importData(final TransferSupport support) {
			if (isFileTransfer(support)) {
				if (!field.isEnabled() || !field.isEditable()) {
					return false;
				}
				final List<File> files = getFiles(support.getTransferable());
				if (!files.isEmpty()) {
					for (final File file : files) {
						if (accept.accepts(file)) {
							field.setText(file.getAbsolutePath());
							field.requestFocusInWindow();
							if (onDrop != null) {
								onDrop.accept(file);
							}
							return true;
						}
					}
					UIManager.getLookAndFeel().provideErrorFeedback(field);
					return false;
				}
				// E.g. an uri list with web links only (copied from a browser): handle it as normal text
				return originalHandler != null && originalHandler.importData(support);
			} else {
				return originalHandler != null && originalHandler.importData(support);
			}
		}

		@Override
		public int getSourceActions(final JComponent component) {
			return originalHandler == null ? NONE : originalHandler.getSourceActions(component);
		}

		@Override
		public void exportAsDrag(final JComponent component, final InputEvent event, final int action) {
			if (originalHandler != null) {
				originalHandler.exportAsDrag(component, event, action);
			}
		}

		@Override
		public void exportToClipboard(final JComponent component, final Clipboard clipboard, final int action) {
			if (originalHandler != null) {
				originalHandler.exportToClipboard(component, clipboard, action);
			}
		}

		@Override
		public Icon getVisualRepresentation(final Transferable transferable) {
			return originalHandler == null ? null : originalHandler.getVisualRepresentation(transferable);
		}
	}
}
